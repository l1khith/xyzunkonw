package com.splitsignal.core.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GridFitLevelSeriesTest {

    @Test
    fun deterministicLevelGenerationAcrossTiers1To35() {
        for (level in 1..35) {
            val c1 = GridFitLevelConfig.forLevel(level, flowTargetDifficulty = 0.5f)
            val c2 = GridFitLevelConfig.forLevel(level, flowTargetDifficulty = 0.5f)
            assertEquals(c1.seed, c2.seed)
            assertEquals(c1.gridSize, c2.gridSize)
            assertEquals(c1.pieceCount, c2.pieceCount)
            assertEquals(c1.anchorCount, c2.anchorCount)

            when {
                level <= 10 -> {
                    assertEquals(6, c1.gridSize)
                    assertEquals(2, c1.anchorCount)
                    assertTrue(c1.pieceCount in 5..6)
                }
                level <= 30 -> {
                    assertTrue(c1.gridSize in 6..7)
                    assertEquals(1, c1.anchorCount)
                    assertTrue(c1.pieceCount in 7..8)
                }
                else -> {
                    assertEquals(8, c1.gridSize)
                    assertEquals(0, c1.anchorCount)
                    assertTrue(c1.pieceCount in 9..11)
                }
            }

            val s1 = GridFitEngine.buildInitialState(c1)
            val s2 = GridFitEngine.buildInitialState(c2)
            assertEquals(s1.pieces, s2.pieces)
            // Every cell on the board is covered by the union of all generated pieces
            val totalPieceCells = s1.pieces.sumOf { it.cells.size }
            assertEquals(c1.gridSize * c1.gridSize, totalPieceCells)
        }
    }

    @Test
    fun starParCalculationAwardsThreeTwoOrOneStars() {
        assertEquals(3, GridFitLevelConfig.computeStars(solveDurationMs = 30_000L, targetParMs = 45_000L, invalidDrops = 0))
        assertEquals(2, GridFitLevelConfig.computeStars(solveDurationMs = 30_000L, targetParMs = 45_000L, invalidDrops = 2))
        assertEquals(1, GridFitLevelConfig.computeStars(solveDurationMs = 60_000L, targetParMs = 45_000L, invalidDrops = 0))
    }

    @Test
    fun progressionStorePersistsGridFitLevelAndBestStars() {
        val storage = InMemoryLocalStorageProvider()
        val store1 = ProgressionStore(storage = storage)
        assertEquals(1, store1.state.value.currentGridFitLevel)

        store1.recordGridFitLevelClear(clearedLevel = 1, starsEarned = 2)
        store1.recordGridFitLevelClear(clearedLevel = 1, starsEarned = 3)
        store1.recordGridFitLevelClear(clearedLevel = 2, starsEarned = 1)

        // Reload from storage into a fresh ProgressionStore
        val store2 = ProgressionStore(storage = storage)
        assertEquals(3, store2.state.value.currentGridFitLevel)
        assertEquals(3, store2.state.value.gridFitBestStars[1])
        assertEquals(1, store2.state.value.gridFitBestStars[2])
    }
}
