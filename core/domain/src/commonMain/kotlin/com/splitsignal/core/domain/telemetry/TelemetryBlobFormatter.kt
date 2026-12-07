package com.splitsignal.core.domain.telemetry

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * UTC calendar date extracted from an epoch millisecond timestamp.
 */
data class UtcDatePartition(
    val year: Int,
    val month: Int,
    val day: Int,
) {
    val yearStr: String get() = year.toString().padStart(4, '0')
    val monthStr: String get() = month.toString().padStart(2, '0')
    val dayStr: String get() = day.toString().padStart(2, '0')
}

/**
 * Formatted `.jsonl` payload and target Hive-partitioned object path ready for blob upload.
 */
data class PartitionedTelemetryBlob(
    val objectPath: String,
    val jsonlPayload: String,
    val recordIds: Set<String>,
)

/**
 * Pure-Kotlin formatter that converts [SessionTelemetryRecord] batches into compact newline-delimited
 * JSON (`.jsonl`) and Hive-partitioned paths (`telemetry_logs/year=YYYY/month=MM/day=DD/mode=MODE/...`).
 */
object TelemetryBlobFormatter {

    private val json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    private const val MILLIS_PER_DAY = 86_400_000L

    /**
     * Converts [timestampMs] in UTC epoch milliseconds to Gregorian `(year, month, day)`
     * using Howard Hinnant's exact civil-from-days algorithm (multiplatform zero-dependency).
     */
    fun utcDateFromEpochMs(timestampMs: Long): UtcDatePartition {
        val z = floorDiv(timestampMs, MILLIS_PER_DAY) + 719_468L
        val era = (if (z >= 0L) z else z - 146_096L) / 146_097L
        val doe = z - era * 146_097L
        val yoe = (doe - doe / 1460L + doe / 36_524L - doe / 146_096L) / 365L
        var y = yoe + era * 400L
        val doy = doe - (365L * yoe + yoe / 4L - yoe / 100L)
        val mp = (5L * doy + 2L) / 153L
        val d = doy - (153L * mp + 2L) / 5L + 1L
        val m = mp + (if (mp < 10L) 3L else -9L)
        if (m <= 2L) y += 1L
        return UtcDatePartition(year = y.toInt(), month = m.toInt(), day = d.toInt())
    }

    private fun floorDiv(a: Long, b: Long): Long {
        var r = a / b
        if ((a xor b) < 0L && r * b != a) r--
        return r
    }

    /**
     * Serializes [records] into compact newline-delimited JSON (`.jsonl`, one JSON object per line).
     */
    fun formatJsonl(records: List<SessionTelemetryRecord>): String {
        if (records.isEmpty()) return ""
        return records.joinToString(separator = "\n") { rec ->
            json.encodeToString(rec)
        }
    }

    /**
     * Builds a deterministic Hive-partitioned blob path for BigQuery / Cloud Storage ingestion:
     * `telemetry_logs/year=YYYY/month=MM/day=DD/mode=${modeId}/batch_${userId}_${timestampMs}.jsonl`
     */
    fun buildPartitionPath(
        date: UtcDatePartition,
        modeId: String,
        userId: String,
        batchTimestampMs: Long,
    ): String {
        val safeMode = modeId.trim().replace(Regex("[^A-Za-z0-9_-]"), "_").ifBlank { "UNKNOWN" }
        val safeUser = userId.trim().replace(Regex("[^A-Za-z0-9_-]"), "_").ifBlank { "LOCAL" }
        return "telemetry_logs/year=${date.yearStr}/month=${date.monthStr}/day=${date.dayStr}/mode=$safeMode/batch_${safeUser}_$batchTimestampMs.jsonl"
    }

    /**
     * Groups [records] by UTC date (`YYYY/MM/DD`) and `modeId`, formatting each partition group
     * into an independent `.jsonl` blob so every object lands in its exact sorted Hive partition.
     */
    fun groupByPartitionAndFormat(records: List<SessionTelemetryRecord>): List<PartitionedTelemetryBlob> {
        if (records.isEmpty()) return emptyList()

        val grouped = records.groupBy { rec ->
            utcDateFromEpochMs(rec.timestampMs) to rec.modeId
        }

        return grouped.entries.map { (key, groupRecords) ->
            val (date, modeId) = key
            val sortedGroup = groupRecords.sortedBy { it.timestampMs }
            val latest = sortedGroup.last()
            val path = buildPartitionPath(
                date = date,
                modeId = modeId,
                userId = latest.userId.ifBlank { "LOCAL" },
                batchTimestampMs = latest.timestampMs,
            )
            PartitionedTelemetryBlob(
                objectPath = path,
                jsonlPayload = formatJsonl(sortedGroup),
                recordIds = sortedGroup.map { it.id }.toSet(),
            )
        }
    }
}
