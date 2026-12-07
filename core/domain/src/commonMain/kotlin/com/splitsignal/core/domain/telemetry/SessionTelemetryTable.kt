package com.splitsignal.core.domain.telemetry

import com.splitsignal.core.domain.LocalStorageProvider
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Multiplatform persistent storage table for `session_telemetry_logs` backed by [LocalStorageProvider].
 * Enforces a strict 500-row rolling retention cap (< 100 KB) and maintains an in-memory descending
 * index on `(modeId, timestampMs)` for sub-millisecond rolling-window queries.
 */
class SessionTelemetryTable(
    private val storage: LocalStorageProvider,
) {
    private val mutex = Mutex()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
    }

    // Primary descending store ordered by timestampMs DESC
    private val rowsByDescTime = mutableListOf<SessionTelemetryRecord>()

    // Composite index: modeId -> records sorted by timestampMs DESC
    private val modeDescIndex = mutableMapOf<String, MutableList<SessionTelemetryRecord>>()

    private val _allLogsFlow = MutableStateFlow<List<SessionTelemetryRecord>>(emptyList())

    init {
        loadFromDisk()
    }

    private fun loadFromDisk() {
        val raw = storage.readText(STORAGE_KEY)
        if (raw.isNullOrBlank()) return
        val decoded = runCatching {
            json.decodeFromString<List<SessionTelemetryRecord>>(raw)
        }.getOrDefault(emptyList())

        val sorted = decoded
            .distinctBy { it.id }
            .sortedByDescending { it.timestampMs }
            .take(MAX_PERSISTED_ROWS)

        rowsByDescTime.clear()
        rowsByDescTime.addAll(sorted)
        rebuildIndexLocked()
        _allLogsFlow.value = rowsByDescTime.toList()
    }

    private fun rebuildIndexLocked() {
        modeDescIndex.clear()
        for (row in rowsByDescTime) {
            modeDescIndex.getOrPut(row.modeId) { mutableListOf() }.add(row)
        }
    }

    /**
     * Inserts [batch] into the persistent table, enforces the 500-row rolling cap,
     * updates the `(modeId, timestampMs)` index, and writes atomically to [LocalStorageProvider].
     */
    suspend fun insertBatch(batch: List<SessionTelemetryRecord>) {
        if (batch.isEmpty()) return
        mutex.withLock {
            val merged = (batch + rowsByDescTime)
                .distinctBy { it.id }
                .sortedByDescending { it.timestampMs }
                .take(MAX_PERSISTED_ROWS)

            rowsByDescTime.clear()
            rowsByDescTime.addAll(merged)
            rebuildIndexLocked()

            val encoded = json.encodeToString(rowsByDescTime)
            storage.writeText(STORAGE_KEY, encoded)
            _allLogsFlow.value = rowsByDescTime.toList()
        }
    }

    /**
     * Queries up to [limit] most recent telemetry logs, optionally scoped to [modeId]
     * using the descending `(modeId, timestampMs)` index.
     */
    suspend fun queryRecent(
        limit: Int = 50,
        modeId: String? = null,
    ): List<SessionTelemetryRecord> {
        val safeLimit = limit.coerceAtLeast(0)
        if (safeLimit == 0) return emptyList()
        return mutex.withLock {
            if (modeId == null) {
                rowsByDescTime.take(safeLimit)
            } else {
                modeDescIndex[modeId]?.take(safeLimit) ?: emptyList()
            }
        }
    }

    /**
     * Returns an observable stream of the latest [limit] telemetry rows ordered by descending timestamp.
     */
    fun observeRecentLogs(limit: Int = 20): Flow<List<SessionTelemetryRecord>> {
        val safeLimit = limit.coerceAtLeast(0)
        return _allLogsFlow.map { list -> list.take(safeLimit) }
    }

    /**
     * Queries up to [limit] unsynced records ordered oldest-first so chronological batches
     * upload cleanly to cloud blob storage.
     */
    suspend fun queryUnsynced(limit: Int = 200): List<SessionTelemetryRecord> {
        val safeLimit = limit.coerceAtLeast(0)
        if (safeLimit == 0) return emptyList()
        return mutex.withLock {
            rowsByDescTime.asReversed()
                .filter { !it.isSynced }
                .take(safeLimit)
        }
    }

    /**
     * Returns count of rows not yet uploaded to cloud blob storage.
     */
    suspend fun unsyncedCount(): Int = mutex.withLock {
        rowsByDescTime.count { !it.isSynced }
    }

    /**
     * Marks matching records as `isSynced = true` locally and persists atomically.
     */
    suspend fun markSynced(ids: Set<String>) {
        if (ids.isEmpty()) return
        mutex.withLock {
            var changed = false
            for (i in rowsByDescTime.indices) {
                val r = rowsByDescTime[i]
                if (!r.isSynced && r.id in ids) {
                    rowsByDescTime[i] = r.copy(isSynced = true)
                    changed = true
                }
            }
            if (!changed) return
            rebuildIndexLocked()
            val encoded = json.encodeToString(rowsByDescTime)
            storage.writeText(STORAGE_KEY, encoded)
            _allLogsFlow.value = rowsByDescTime.toList()
        }
    }

    /**
     * Returns total currently persisted row count.
     */
    suspend fun rowCount(): Int = mutex.withLock { rowsByDescTime.size }

    /**
     * Clears all rows from the telemetry table and disk storage.
     */
    suspend fun clear() {
        mutex.withLock {
            rowsByDescTime.clear()
            modeDescIndex.clear()
            storage.writeText(STORAGE_KEY, "[]")
            _allLogsFlow.value = emptyList()
        }
    }

    companion object {
        const val STORAGE_KEY = "session_telemetry_logs_v1"
        const val MAX_PERSISTED_ROWS = 500
    }
}
