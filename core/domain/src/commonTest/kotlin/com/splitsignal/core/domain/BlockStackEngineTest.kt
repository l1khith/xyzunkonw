package com.splitsignal.core.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BlockStackEngineTest {

    @Test
    fun identicalSeedAndMatchDifficultyProduceIdenticalPieceStreamAndGravity() {
        val engineA = BlockStackEngine(seed = 0x1234ABCDu, matchDifficulty = 0.5f, isRace = true, autoStartLoop = false)
        val engineB = BlockStackEngine(seed = 0x1234ABCDu, matchDifficulty = 0.5f, isRace = true, autoStartLoop = false)

        assertEquals(engineA.state.value.activePiece?.type, engineB.state.value.activePiece?.type)
        assertEquals(engineA.state.value.nextQueue, engineB.state.value.nextQueue)
        assertEquals(engineA.state.value.dropIntervalMs, engineB.state.value.dropIntervalMs)

        repeat(5) {
            engineA.hardDrop()
            engineB.hardDrop()
            assertEquals(engineA.state.value.activePiece?.type, engineB.state.value.activePiece?.type)
            assertEquals(engineA.state.value.nextQueue, engineB.state.value.nextQueue)
        }
    }

    @Test
    fun lockDelayResetsUpToMaxResetsThenLocks() {
        val engine = BlockStackEngine(seed = 0xBEEF0001u, matchDifficulty = 0.5f, autoStartLoop = false)
        // Drop piece until it rests on the floor
        while (!engine.state.value.isLocking && !engine.state.value.isGameOver) {
            engine.softDrop()
        }
        assertTrue(engine.state.value.isLocking)
        assertEquals(BlockStackEngine.LOCK_DELAY_MS, engine.state.value.lockDelayRemainingMs)

        // Advance 400ms (still < 500ms)
        engine.tick(400L)
        assertEquals(100L, engine.state.value.lockDelayRemainingMs)

        // Move left/right to trigger lock reset back to 500ms
        val moved = engine.moveLeft() || engine.moveRight()
        assertTrue(moved)
        assertEquals(BlockStackEngine.LOCK_DELAY_MS, engine.state.value.lockDelayRemainingMs)
        assertEquals(1, engine.state.value.lockResetCount)

        // Expire remaining 500ms lock delay
        val initialPiece = engine.state.value.activePiece
        engine.tick(500L)
        assertTrue(engine.state.value.activePiece !== initialPiece)
    }

    @Test
    fun dangerZoneTriggersWhenBlocksReachRow15() {
        val engine = BlockStackEngine(seed = 0xCAFE1234u, matchDifficulty = 0.5f, autoStartLoop = false)
        assertFalse(engine.state.value.isDangerZone)

        // Stack pieces in the center until danger zone (row >= 15) or game over
        var steps = 0
        while (!engine.state.value.isDangerZone && !engine.state.value.isGameOver && steps < 40) {
            engine.hardDrop()
            steps++
        }
        assertTrue(engine.state.value.isDangerZone)
    }
}
