package com.splitsignal.core.domain

import com.splitsignal.core.domain.telemetry.SessionTelemetryRecord
import com.splitsignal.core.domain.telemetry.SessionTelemetryTable
import com.splitsignal.core.domain.telemetry.TelemetryBlobFormatter
import com.splitsignal.core.domain.telemetry.TelemetryBlobUploader
import com.splitsignal.core.domain.telemetry.TelemetryOutcome
import com.splitsignal.core.domain.telemetry.TelemetrySyncCoordinator
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TelemetryBlobSyncTest {

    private val json = Json { ignoreUnknownKeys = true }

    private fun makeRecord(
        id: String,
        modeId: String,
        timestampMs: Long,
        userId: String = "KMP-42",
    ) = SessionTelemetryRecord(
        id = id,
        sessionId = "SESS-1",
        userId = userId,
        timestampMs = timestampMs,
        modeId = modeId,
        isMultiplayer = false,
        targetDifficulty = 0.55f,
        solveDurationMs = 32_000L,
        targetParMs = 60_000L,
        mistakeCount = 1,
        avgHesitationMs = 1100L,
        nearbyPeersCount = 0,
        outcome = TelemetryOutcome.WIN,
        eloDelta = 15,
    )

    @Test
    fun utcDateAndHivePartitionPathsMatchStandardUtcCalendar() {
        val epoch = TelemetryBlobFormatter.utcDateFromEpochMs(0L)
        assertEquals("1970", epoch.yearStr)
        assertEquals("01", epoch.monthStr)
        assertEquals("01", epoch.dayStr)

        // 2024-02-29T12:00:00Z (leap day)
        val leapDay = TelemetryBlobFormatter.utcDateFromEpochMs(1_709_208_000_000L)
        assertEquals("2024", leapDay.yearStr)
        assertEquals("02", leapDay.monthStr)
        assertEquals("29", leapDay.dayStr)

        // 2026-11-27T00:00:00Z
        val nov27 = TelemetryBlobFormatter.utcDateFromEpochMs(1_795_737_600_000L)
        assertEquals("2026", nov27.yearStr)
        assertEquals("11", nov27.monthStr)
        assertEquals("27", nov27.dayStr)

        val path = TelemetryBlobFormatter.buildPartitionPath(
            date = nov27,
            modeId = "CHECKERS",
            userId = "KMP-42",
            batchTimestampMs = 1_795_737_600_000L,
        )
        assertEquals(
            "telemetry_logs/year=2026/month=11/day=27/mode=CHECKERS/batch_KMP-42_1795737600000.jsonl",
            path,
        )
    }

    @Test
    fun formatsJsonlAndGroupsByDateAndMode() {
        val day1Ts = 1_795_737_600_000L // 2026-11-27
        val day2Ts = day1Ts + 86_400_000L // 2026-11-28

        val records = listOf(
            makeRecord("R1", "CHECKERS", day1Ts + 1000L),
            makeRecord("R2", "CHECKERS", day1Ts + 2000L),
            makeRecord("R3", "SUDOKU_6X6", day1Ts + 3000L),
            makeRecord("R4", "CHECKERS", day2Ts + 1000L),
        )

        val blobs = TelemetryBlobFormatter.groupByPartitionAndFormat(records)
        assertEquals(3, blobs.size)

        val day1Checkers = blobs.first { it.objectPath.contains("day=27/mode=CHECKERS") }
        val lines = day1Checkers.jsonlPayload.lines()
        assertEquals(2, lines.size)
        val decodedFirst = json.decodeFromString<SessionTelemetryRecord>(lines[0])
        assertEquals("R1", decodedFirst.id)
        assertEquals("KMP-42", decodedFirst.userId)
    }

    @Test
    fun syncCoordinatorRespectsThresholdAndMarksSyncedOnlyOnUploadSuccess() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val storage = InMemoryLocalStorageProvider()
        val table = SessionTelemetryTable(storage)

        val uploadedPaths = mutableListOf<String>()
        var shouldSucceed = true
        var shouldThrow = false

        val fakeUploader = object : TelemetryBlobUploader {
            override suspend fun uploadJsonlBlob(objectPath: String, jsonlPayload: String): Boolean {
                if (shouldThrow) throw IllegalStateException("Network offline")
                if (!shouldSucceed) return false
                uploadedPaths.add(objectPath)
                return true
            }
        }

        val coordinator = TelemetrySyncCoordinator(
            table = table,
            uploader = fakeUploader,
            scope = this,
            ioDispatcher = dispatcher,
        )

        // 5 unsynced rows -> below threshold (10) -> non-forced sync skips upload
        val smallBatch = (1..5).map {
            makeRecord("R$it", "CHECKERS", 1_795_737_600_000L + it * 1000L)
        }
        table.insertBatch(smallBatch)
        assertEquals(0, coordinator.flushUnsyncedToCloud(force = false))
        assertEquals(5, table.unsyncedCount())

        // Add 5 more -> hits 10 unsynced rows -> upload triggers and fails -> rows stay unsynced
        val secondBatch = (6..10).map {
            makeRecord("R$it", "CHECKERS", 1_795_737_600_000L + it * 1000L)
        }
        table.insertBatch(secondBatch)

        shouldSucceed = false
        assertEquals(0, coordinator.flushUnsyncedToCloud(force = false))
        assertEquals(10, table.unsyncedCount())

        // Throwing exception fails silently without marking synced
        shouldThrow = true
        assertEquals(0, coordinator.flushUnsyncedToCloud(force = false))
        assertEquals(10, table.unsyncedCount())

        // Recover network -> succeeds -> all 10 marked isSynced = true
        shouldThrow = false
        shouldSucceed = true
        val synced = coordinator.flushUnsyncedToCloud(force = false)
        assertEquals(10, synced)
        assertEquals(0, table.unsyncedCount())
        assertTrue(uploadedPaths.isNotEmpty())
        assertFalse(table.queryRecent(limit = 10).any { !it.isSynced })
    }
}
