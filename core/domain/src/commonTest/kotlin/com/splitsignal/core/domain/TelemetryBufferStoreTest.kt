package com.splitsignal.core.domain

import com.splitsignal.core.domain.ml.FlowDifficultyRegressor
import com.splitsignal.core.domain.ml.IntentBanditEngine
import com.splitsignal.core.domain.telemetry.SessionTelemetryRecord
import com.splitsignal.core.domain.telemetry.SessionTelemetryTable
import com.splitsignal.core.domain.telemetry.TelemetryBufferStore
import com.splitsignal.core.domain.telemetry.TelemetryOutcome
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TelemetryBufferStoreTest {

    private fun makeRecord(
        index: Int,
        modeId: String = "SUDOKU_6X6",
        timestampMs: Long = 1_000_000L + index * 1000L,
        outcome: TelemetryOutcome = TelemetryOutcome.WIN,
        userId: String = "KMP-TEST",
    ) = SessionTelemetryRecord(
        id = "LOG-$index",
        sessionId = "SESS-1",
        userId = userId,
        timestampMs = timestampMs,
        modeId = modeId,
        isMultiplayer = false,
        targetDifficulty = 0.5f,
        solveDurationMs = 45_000L,
        targetParMs = 90_000L,
        mistakeCount = 0,
        avgHesitationMs = 1200L,
        nearbyPeersCount = 0,
        outcome = outcome,
        eloDelta = 12,
    )

    @Test
    fun batchFlushesAutomaticallyAtThresholdAndRespectsRamCap() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val storage = InMemoryLocalStorageProvider()
        val table = SessionTelemetryTable(storage)
        val buffer = TelemetryBufferStore(table = table, scope = this, ioDispatcher = dispatcher)

        // Add 9 items without immediate flush -> remains in RAM buffer
        for (i in 1..9) {
            buffer.record(makeRecord(i), flushImmediately = false)
        }
        assertEquals(9, buffer.ramBufferSize())
        assertEquals(0, table.rowCount())

        // 10th item hits FLUSH_BATCH_THRESHOLD (10) -> triggers async flush
        buffer.record(makeRecord(10), flushImmediately = false)
        advanceUntilIdle()

        assertEquals(0, buffer.ramBufferSize())
        assertEquals(10, table.rowCount())
        val stored = table.queryRecent(limit = 5)
        assertEquals("LOG-10", stored.first().id)
        assertEquals("KMP-TEST", stored.first().userId)
    }

    @Test
    fun enforces500RowRollingCapOnFlush() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val storage = InMemoryLocalStorageProvider()
        val table = SessionTelemetryTable(storage)
        val buffer = TelemetryBufferStore(table = table, scope = this, ioDispatcher = dispatcher)

        val initialBatch = (1..525).map { makeRecord(it, timestampMs = it * 1000L) }
        table.insertBatch(initialBatch)

        assertEquals(500, table.rowCount())
        val recent = table.queryRecent(limit = 10)
        assertEquals("LOG-525", recent.first().id)

        // Adding another batch via buffer still caps at 500
        for (i in 526..535) {
            buffer.record(makeRecord(i, timestampMs = i * 1000L), flushImmediately = false)
        }
        advanceUntilIdle()

        assertEquals(500, table.rowCount())
        val newest = table.queryRecent(limit = 1).first()
        assertEquals("LOG-535", newest.id)
    }

    @Test
    fun descendingModeIndexAndRestartHydration() = runTest {
        val storage = InMemoryLocalStorageProvider()
        val table1 = SessionTelemetryTable(storage)
        val batch = listOf(
            makeRecord(1, modeId = "CHECKERS", timestampMs = 1000L),
            makeRecord(2, modeId = "SUDOKU_6X6", timestampMs = 2000L),
            makeRecord(3, modeId = "CHECKERS", timestampMs = 3000L),
        )
        table1.insertBatch(batch)

        // Simulate restart with fresh table & ML instances reading from same storage
        val table2 = SessionTelemetryTable(storage)
        val checkersOnly = table2.queryRecent(limit = 10, modeId = "CHECKERS")
        assertEquals(2, checkersOnly.size)
        assertEquals("LOG-3", checkersOnly[0].id)
        assertEquals("LOG-1", checkersOnly[1].id)

        val recentFlow = table2.observeRecentLogs(limit = 2).first()
        assertEquals(2, recentFlow.size)
        assertEquals("LOG-3", recentFlow[0].id)

        val history = table2.queryRecent(limit = 50)
        val regressor = FlowDifficultyRegressor(storage)
        regressor.hydrate(history)
        assertTrue(regressor.getModelState("CHECKERS").sampleCount >= 2)

        val bandit = IntentBanditEngine(storage)
        bandit.hydrate(history)
    }
}
