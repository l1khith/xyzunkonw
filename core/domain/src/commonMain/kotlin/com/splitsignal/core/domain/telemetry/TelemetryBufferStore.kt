package com.splitsignal.core.domain.telemetry

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Bounded RAM-to-DB telemetry pipeline.
 * Buffers round logs in an in-memory [ArrayDeque] (capped at [MAX_RAM_BUFFER_SIZE] items) behind a [Mutex]
 * so gameplay and UI interactions never block on disk I/O. Flushes asynchronously on round completion,
 * when `buffer.size >= FLUSH_BATCH_THRESHOLD` (10), or on app backgrounding.
 */
class TelemetryBufferStore(
    private val table: SessionTelemetryTable,
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val syncCoordinator: TelemetrySyncCoordinator? = null,
) {
    private val bufferMutex = Mutex()
    private val ramBuffer = ArrayDeque<SessionTelemetryRecord>(MAX_RAM_BUFFER_SIZE)

    /**
     * Enqueues a [record] into the bounded RAM ring buffer.
     * Triggers an async flush if [flushImmediately] is `true` (e.g. round completion)
     * or if the RAM buffer reaches [FLUSH_BATCH_THRESHOLD].
     */
    suspend fun record(
        record: SessionTelemetryRecord,
        flushImmediately: Boolean = false,
    ) {
        var shouldFlush = flushImmediately
        bufferMutex.withLock {
            if (ramBuffer.size >= MAX_RAM_BUFFER_SIZE) {
                ramBuffer.removeFirst()
            }
            ramBuffer.addLast(record)
            if (ramBuffer.size >= FLUSH_BATCH_THRESHOLD) {
                shouldFlush = true
            }
        }
        if (shouldFlush) {
            scope.launch(ioDispatcher) {
                flush()
            }
        }
    }

    /**
     * Synchronous-safe non-suspending enqueue helper for UI event handlers.
     */
    fun recordAsync(
        record: SessionTelemetryRecord,
        flushImmediately: Boolean = true,
    ) {
        scope.launch(ioDispatcher) {
            record(record = record, flushImmediately = flushImmediately)
        }
    }

    /**
     * Drains all buffered items from RAM and persists them to [SessionTelemetryTable]
     * enforcing the 500-row rolling cap.
     */
    suspend fun flush() {
        val batch: List<SessionTelemetryRecord> = bufferMutex.withLock {
            if (ramBuffer.isEmpty()) return
            val snapshot = ramBuffer.toList()
            ramBuffer.clear()
            snapshot
        }
        table.insertBatch(batch)
        syncCoordinator?.scheduleOpportunisticSync()
    }

    /**
     * Flushes any pending RAM telemetry records when the app moves to background or disposes,
     * and opportunistically syncs queued batches to cloud storage if threshold is met.
     */
    fun flushOnBackground() {
        scope.launch(ioDispatcher) {
            flush()
            syncCoordinator?.scheduleOpportunisticSync()
        }
    }

    /**
     * Queries the latest [limit] persisted rows from the local database table.
     */
    suspend fun queryRecent(
        limit: Int = 50,
        modeId: String? = null,
    ): List<SessionTelemetryRecord> = table.queryRecent(limit = limit, modeId = modeId)

    /**
     * Observes the latest [limit] persisted rows for UI surfaces such as Profile Recent Matches.
     */
    fun observeRecentLogs(limit: Int = 20): Flow<List<SessionTelemetryRecord>> =
        table.observeRecentLogs(limit = limit)

    /**
     * Returns current number of unflushed items in the RAM buffer (for diagnostics/tests).
     */
    suspend fun ramBufferSize(): Int = bufferMutex.withLock { ramBuffer.size }

    companion object {
        const val MAX_RAM_BUFFER_SIZE = 20
        const val FLUSH_BATCH_THRESHOLD = 10
    }
}
