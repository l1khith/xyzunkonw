package com.splitsignal.core.domain.ml

import com.splitsignal.core.domain.LocalStorageProvider
import com.splitsignal.core.domain.telemetry.SessionTelemetryRecord
import com.splitsignal.core.domain.telemetry.TelemetryOutcome
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.math.exp

/**
 * Output recommendation from [FlowDifficultyRegressor] guiding adaptive board density
 * and fatigue-aware reflex switches while keeping user win probability around 72%–78%.
 */
data class FlowRecommendation(
    val modeId: String,
    val targetDifficulty: Float,
    val predictedWinProb: Float,
    val easeConstraints: Boolean,
    val suggestReflexReset: Boolean,
    val fatigueDetected: Boolean,
)

@Serializable
data class ModeFlowModelState(
    val weights: List<Double> = listOf(0.8, -0.35, -0.45, -0.25, -0.15),
    val currentTargetDifficulty: Float = 0.5f,
    val emaWinRate: Float = 0.75f,
    val sampleCount: Int = 0,
)

/**
 * Model 1: Dynamic Difficulty & Flow Controller.
 *
 * Uses online L2-regularized logistic/ridge regression combined with exponential Kalman-style
 * smoothing over a 4-factor Skill & Fatigue Vector (`solveSpeedRatio`, `errorBurstRate`,
 * `normalizedHesitation`, `sessionLengthMinutes`).
 * Keeps predicted solve probability anchored in the 72%–78% psychological flow sweet spot.
 */
class FlowDifficultyRegressor(
    private val storage: LocalStorageProvider? = null,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val modeModels = mutableMapOf<String, ModeFlowModelState>()

    init {
        loadFromStorage()
    }

    private fun loadFromStorage() {
        val raw = storage?.readText(STORAGE_KEY) ?: return
        val decoded = runCatching {
            json.decodeFromString<Map<String, ModeFlowModelState>>(raw)
        }.getOrNull() ?: return
        modeModels.clear()
        modeModels.putAll(decoded)
    }

    private fun persistToStorage() {
        val s = storage ?: return
        val encoded = runCatching { json.encodeToString(modeModels) }.getOrNull() ?: return
        s.writeText(STORAGE_KEY, encoded)
    }

    /**
     * Hydrates the regressor's weights and moving averages from historical [SessionTelemetryRecord] rows
     * ordered oldest-to-newest so recent sessions have the strongest influence.
     */
    fun hydrate(records: List<SessionTelemetryRecord>) {
        if (records.isEmpty()) return
        val chronological = records.sortedBy { it.timestampMs }
        for (rec in chronological) {
            updateInternal(
                record = rec,
                sessionLengthMinutes = 5f,
                persist = false,
            )
        }
        persistToStorage()
    }

    /**
     * Updates online weights for [record.modeId] after a completed or abandoned round.
     */
    fun update(
        record: SessionTelemetryRecord,
        sessionLengthMinutes: Float = 0f,
    ) {
        updateInternal(
            record = record,
            sessionLengthMinutes = sessionLengthMinutes,
            persist = true,
        )
    }

    private fun updateInternal(
        record: SessionTelemetryRecord,
        sessionLengthMinutes: Float,
        persist: Boolean,
    ) {
        val current = modeModels[record.modeId] ?: ModeFlowModelState()
        val features = extractFeatureVector(record, sessionLengthMinutes)
        val y = if (record.outcome == TelemetryOutcome.WIN) 1.0 else 0.0

        val z = dot(current.weights, features)
        val predWinProb = sigmoid(z)
        val error = predWinProb - y

        // Online Ridge-regularized gradient step
        val updatedWeights = current.weights.mapIndexed { idx, w ->
            val grad = error * features[idx] + RIDGE_LAMBDA * w
            (w - LEARNING_RATE * grad).coerceIn(-3.0, 3.0)
        }

        // Kalman-style EMA update for observed win rate
        val nextEmaWin = (1f - EMA_ALPHA) * current.emaWinRate + EMA_ALPHA * y.toFloat()

        // Adjust target difficulty to steer win probability into [0.72, 0.78]
        val flowError = nextEmaWin - TARGET_FLOW_CENTER
        val speedRatio = if (record.targetParMs > 0L) {
            record.solveDurationMs.toFloat() / record.targetParMs.toFloat()
        } else 1.0f

        var deltaDiff = if (record.isMultiplayer) {
            // In 1v1 duels, calibrate personal difficulty solely from own speed & mistake rate
            // against shared par—never penalizing baseline when losing to a higher-Elo peer.
            when {
                speedRatio < 0.70f && record.mistakeCount == 0 -> 0.04f
                record.mistakeCount >= 3 -> -0.04f
                else -> 0f
            }
        } else {
            val baseStep = flowError * DIFFICULTY_STEP_SCALE
            when {
                record.outcome == TelemetryOutcome.WIN && speedRatio < 0.65f && record.mistakeCount == 0 -> baseStep + 0.05f
                record.mistakeCount >= 3 || record.outcome == TelemetryOutcome.ABANDON -> baseStep - 0.08f
                else -> baseStep
            }
        }

        val nextTargetDiff = (current.currentTargetDifficulty + deltaDiff).coerceIn(0.10f, 0.95f)

        modeModels[record.modeId] = ModeFlowModelState(
            weights = updatedWeights,
            currentTargetDifficulty = nextTargetDiff,
            emaWinRate = nextEmaWin,
            sampleCount = current.sampleCount + 1,
        )

        if (persist) {
            persistToStorage()
        }
    }

    /**
     * Predicts the optimal target difficulty and detects cognitive fatigue for [modeId].
     */
    fun predictFlowRecommendation(
        modeId: String,
        sessionLengthMinutes: Float,
        currentHesitationMs: Long,
    ): FlowRecommendation {
        val model = modeModels[modeId] ?: ModeFlowModelState()

        val fatigueDetected = sessionLengthMinutes >= FATIGUE_MINUTES_THRESHOLD &&
            currentHesitationMs >= FATIGUE_HESITATION_MS

        val probeFeatures = listOf(
            1.0,
            1.0, // nominal speed ratio
            if (model.emaWinRate < 0.68f) 0.35 else 0.05,
            (currentHesitationMs.toDouble() / HESITATION_NORM_MS).coerceIn(0.0, 2.0),
            (sessionLengthMinutes.toDouble() / 20.0).coerceIn(0.0, 1.5),
        )
        val predWinProb = sigmoid(dot(model.weights, probeFeatures)).toFloat()

        val easeConstraints = fatigueDetected || predWinProb < FLOW_LOW_BOUND
        val adjustedDiff = if (fatigueDetected) {
            (model.currentTargetDifficulty - 0.12f).coerceAtLeast(0.15f)
        } else {
            model.currentTargetDifficulty
        }

        return FlowRecommendation(
            modeId = modeId,
            targetDifficulty = adjustedDiff,
            predictedWinProb = predWinProb,
            easeConstraints = easeConstraints,
            suggestReflexReset = fatigueDetected,
            fatigueDetected = fatigueDetected,
        )
    }

    /**
     * Returns the current learned state for diagnostics/testing.
     */
    fun getModelState(modeId: String): ModeFlowModelState =
        modeModels[modeId] ?: ModeFlowModelState()

    private fun extractFeatureVector(
        record: SessionTelemetryRecord,
        sessionLengthMinutes: Float,
    ): List<Double> {
        val speedRatio = if (record.targetParMs > 0L) {
            (record.solveDurationMs.toDouble() / record.targetParMs.toDouble()).coerceIn(0.1, 3.0)
        } else 1.0
        val errorRate = (record.mistakeCount.toDouble() / 5.0).coerceIn(0.0, 2.0)
        val hesitation = (record.avgHesitationMs.toDouble() / HESITATION_NORM_MS).coerceIn(0.0, 2.5)
        val sessionNorm = (sessionLengthMinutes.toDouble() / 20.0).coerceIn(0.0, 2.0)
        return listOf(1.0, speedRatio, errorRate, hesitation, sessionNorm)
    }

    private fun dot(a: List<Double>, b: List<Double>): Double {
        var sum = 0.0
        val n = minOf(a.size, b.size)
        for (i in 0 until n) {
            sum += a[i] * b[i]
        }
        return sum
    }

    private fun sigmoid(x: Double): Double = 1.0 / (1.0 + exp(-x.coerceIn(-12.0, 12.0)))

    companion object {
        const val STORAGE_KEY = "ml_flow_regressor_v1"
        const val TARGET_FLOW_CENTER = 0.75f
        const val FLOW_LOW_BOUND = 0.72f
        const val FLOW_HIGH_BOUND = 0.78f
        private const val LEARNING_RATE = 0.08
        private const val RIDGE_LAMBDA = 0.01
        private const val EMA_ALPHA = 0.25f
        private const val DIFFICULTY_STEP_SCALE = 0.22f
        private const val HESITATION_NORM_MS = 3500.0
        private const val FATIGUE_MINUTES_THRESHOLD = 12f
        private const val FATIGUE_HESITATION_MS = 4500L
    }
}
