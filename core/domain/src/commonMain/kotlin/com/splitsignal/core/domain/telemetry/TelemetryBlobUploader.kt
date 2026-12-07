package com.splitsignal.core.domain.telemetry

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Multiplatform blob storage uploader contract for writing Hive-partitioned `.jsonl` telemetry
 * batches to Firebase Cloud Storage or an offline no-op sink.
 */
interface TelemetryBlobUploader {
    /**
     * Uploads [jsonlPayload] to [objectPath] and returns `true` only if the remote store
     * acknowledged durable persistence (HTTP 2xx). Returns `false` on network or config errors.
     */
    suspend fun uploadJsonlBlob(
        objectPath: String,
        jsonlPayload: String,
    ): Boolean
}

/**
 * Offline-safe fallback [TelemetryBlobUploader] used in tests or when cloud upload is unconfigured.
 */
class NoOpTelemetryBlobUploader : TelemetryBlobUploader {
    override suspend fun uploadJsonlBlob(
        objectPath: String,
        jsonlPayload: String,
    ): Boolean = false
}

/**
 * Coordinates opportunistic, non-blocking uploads of unsynced rows from [SessionTelemetryTable]
 * into partitioned cloud `.jsonl` batches via [TelemetryBlobUploader].
 */
class TelemetrySyncCoordinator(
    private val table: SessionTelemetryTable,
    private val uploader: TelemetryBlobUploader,
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    private val syncMutex = Mutex()

    /**
     * Triggers an asynchronous sync check in the background without blocking callers.
     */
    fun scheduleOpportunisticSync() {
        scope.launch(ioDispatcher) {
            flushUnsyncedToCloud(force = false)
        }
    }

    /**
     * Uploads unsynced telemetry batches grouped by `(UTC date, modeId)` when
     * `unsyncedCount >= SYNC_BATCH_THRESHOLD` (or immediately if [force] is `true`).
     *
     * Marks rows `isSynced = true` ONLY when [TelemetryBlobUploader.uploadJsonlBlob] returns `true`.
     * Fails silently on network exceptions so UI flow is never interrupted.
     *
     * @return Number of telemetry records marked as synced during this invocation.
     */
    suspend fun flushUnsyncedToCloud(force: Boolean = false): Int {
        return syncMutex.withLock {
            val unsyncedTotal = table.unsyncedCount()
            if (unsyncedTotal == 0 || (!force && unsyncedTotal < SYNC_BATCH_THRESHOLD)) {
                return@withLock 0
            }

            val unsyncedRecords = table.queryUnsynced(limit = MAX_SYNC_BATCH_RECORDS)
            if (unsyncedRecords.isEmpty()) return@withLock 0

            val blobs = TelemetryBlobFormatter.groupByPartitionAndFormat(unsyncedRecords)
            var totalSyncedCount = 0

            for (blob in blobs) {
                val uploaded = runCatching {
                    uploader.uploadJsonlBlob(
                        objectPath = blob.objectPath,
                        jsonlPayload = blob.jsonlPayload,
                    )
                }.getOrDefault(false)

                if (uploaded) {
                    table.markSynced(blob.recordIds)
                    totalSyncedCount += blob.recordIds.size
                }
            }
            totalSyncedCount
        }
    }

    companion object {
        const val SYNC_BATCH_THRESHOLD = 10
        const val MAX_SYNC_BATCH_RECORDS = 200
    }
}
