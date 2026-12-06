package com.splitsignal.core.domain

/**
 * Deterministic level configuration for [GridFitEngine] across Solo Campaign chapters:
 * - Levels 1–10 (Foundations): 6x6 grid, 5–6 shapes, 2 pre-placed anchor blocks
 * - Levels 11–30 (Tactical Pack): 6x6 / 7x7 grid, 7–8 shapes, 1 pre-placed anchor block
 * - Levels 31+ (Master Series): 8x8 grid, 9–11 polyominoes, 0 pre-placed anchors
 */
data class GridFitLevelConfig(
    val levelNumber: Int,
    val seed: UInt,
    val gridSize: Int,
    val pieceCount: Int,
    val anchorCount: Int,
    val targetDifficulty: Float,
    val targetParMs: Long,
) {
    companion object {
        fun forLevel(
            levelNumber: Int,
            flowTargetDifficulty: Float = 0.5f,
        ): GridFitLevelConfig {
            val safeLevel = levelNumber.coerceAtLeast(1)
            val seed = Fnv1a.hash32("grid_fit_level_$safeLevel")
            val clampedFlow = flowTargetDifficulty.coerceIn(0.1f, 0.95f)

            val gridSize: Int
            val pieceCount: Int
            val anchorCount: Int
            val baseParSec: Long

            when {
                safeLevel <= 10 -> {
                    gridSize = 6
                    pieceCount = if (safeLevel <= 5) 5 else 6
                    anchorCount = 2
                    baseParSec = 45L
                }
                safeLevel <= 30 -> {
                    gridSize = if (safeLevel <= 18) 6 else 7
                    pieceCount = if (safeLevel <= 20) 7 else 8
                    anchorCount = 1
                    baseParSec = if (gridSize == 6) 55L else 70L
                }
                else -> {
                    gridSize = 8
                    pieceCount = (9 + ((safeLevel - 31) % 3)).coerceIn(9, 11)
                    anchorCount = 0
                    baseParSec = 90L
                }
            }

            // Modulate par time slightly with FlowDifficultyRegressor so fast solvers get tighter par clocks
            val parMultiplier = 1.15f - clampedFlow * 0.30f
            val targetParMs = (baseParSec * 1000L * parMultiplier).toLong().coerceAtLeast(20_000L)

            return GridFitLevelConfig(
                levelNumber = safeLevel,
                seed = seed,
                gridSize = gridSize,
                pieceCount = pieceCount,
                anchorCount = anchorCount,
                targetDifficulty = clampedFlow,
                targetParMs = targetParMs,
            )
        }

        /**
         * Computes 1–3 star mastery rating on level completion.
         * - 3 stars: solved <= targetParMs with 0 invalid placement attempts
         * - 2 stars: solved <= targetParMs
         * - 1 star: solved over par time
         */
        fun computeStars(
            solveDurationMs: Long,
            targetParMs: Long,
            invalidDrops: Int,
        ): Int = when {
            solveDurationMs <= targetParMs && invalidDrops == 0 -> 3
            solveDurationMs <= targetParMs -> 2
            else -> 1
        }
    }
}
