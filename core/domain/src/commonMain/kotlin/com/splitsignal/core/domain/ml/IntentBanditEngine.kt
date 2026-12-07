package com.splitsignal.core.domain.ml

import com.splitsignal.core.domain.GameType
import com.splitsignal.core.domain.LocalStorageProvider
import com.splitsignal.core.domain.telemetry.SessionTelemetryRecord
import com.splitsignal.core.domain.telemetry.TelemetryOutcome
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Candidate Hero recommendations strictly constrained to our frozen December 13 lineup:
 * SUDOKU, CROSS_MATH, KENKEN, MINDSNAP, MEMORY_MATRIX, and CHECKERS (Solo / 1v1).
 */
@Serializable
enum class BanditArm(
    val targetGameType: GameType,
    val isMultiplayer: Boolean,
) {
    SOCIAL_CHECKERS_DUEL(GameType.CHECKERS, isMultiplayer = true),
    RAPID_MINDSNAP_BLITZ(GameType.MINDSNAP, isMultiplayer = false),
    MEMORY_MATRIX_RESET(GameType.MEMORY_MATRIX, isMultiplayer = false),
    STREAK_DAILY_WORKOUT(GameType.CROSS_MATH, isMultiplayer = false),
    SUDOKU_FLOW(GameType.SUDOKU_6X6, isMultiplayer = false),
    CROSS_MATH_FLOW(GameType.CROSS_MATH, isMultiplayer = false),
    KENKEN_FLOW(GameType.KENKEN, isMultiplayer = false),
    CHECKERS_SOLO(GameType.CHECKERS, isMultiplayer = false),
}

/**
 * Environmental and player context passed to [IntentBanditEngine].
 */
data class BanditContext(
    val hourOfDay: Int,
    val sessionDurationMinutes: Float,
    val nearbyPeersCount: Int,
    val nearestPeerName: String? = null,
    val streakDays: Int = 0,
    val dailyCompletedToday: Boolean = false,
    val recentModeIds: List<String> = emptyList(),
    val fatigueDetected: Boolean = false,
)

/**
 * Ranked Hero action rendered in clean natural copy on the Play screen.
 */
data class HeroRecommendation(
    val arm: BanditArm,
    val eyebrow: String,
    val title: String,
    val subtitle: String,
    val ctaLabel: String,
    val targetGameType: GameType,
    val isMultiplayer: Boolean,
)

@Serializable
data class BetaArmStats(
    val alpha: Double = 2.0,
    val beta: Double = 2.0,
)

/**
 * Model 2: Intent & Next-Best-Action Contextual Multi-Armed Bandit.
 *
 * Uses Thompson Sampling over Beta(alpha, beta) reward weights conditioned on context
 * (time of day, Wi-Fi peers in range, session duration, streak status, fatigue, and last modes).
 * All surfaced candidate arms strictly map to enabled December 13 games.
 */
class IntentBanditEngine(
    private val storage: LocalStorageProvider? = null,
    private val random: Random = Random.Default,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val armStats = mutableMapOf<String, BetaArmStats>()

    init {
        loadFromStorage()
    }

    private fun loadFromStorage() {
        val raw = storage?.readText(STORAGE_KEY) ?: return
        val decoded = runCatching {
            json.decodeFromString<Map<String, BetaArmStats>>(raw)
        }.getOrNull() ?: return
        armStats.clear()
        armStats.putAll(decoded)
    }

    private fun persistToStorage() {
        val s = storage ?: return
        val encoded = runCatching { json.encodeToString(armStats) }.getOrNull() ?: return
        s.writeText(STORAGE_KEY, encoded)
    }

    /**
     * Hydrates empirical arm priors from the last 50 rows of `session_telemetry_logs`.
     */
    fun hydrate(records: List<SessionTelemetryRecord>) {
        if (records.isEmpty()) return
        for (rec in records) {
            val matchingArm = mapRecordToArm(rec)
            val key = matchingArm.name
            val stats = armStats[key] ?: BetaArmStats()
            val updated = when (rec.outcome) {
                TelemetryOutcome.WIN -> stats.copy(alpha = stats.alpha + 0.6)
                TelemetryOutcome.LOSS -> stats.copy(alpha = stats.alpha + 0.25, beta = stats.beta + 0.15)
                TelemetryOutcome.ABANDON, TelemetryOutcome.TIMEOUT -> stats.copy(beta = stats.beta + 0.5)
            }
            armStats[key] = updated
        }
        persistToStorage()
    }

    /**
     * Ranks candidate arms via Thompson Sampling + context priors and returns the top Hero action.
     */
    fun recommendHeroAction(context: BanditContext): HeroRecommendation {
        val candidates = eligibleArms(context)
        var bestArm = BanditArm.SUDOKU_FLOW
        var bestScore = Double.NEGATIVE_INFINITY

        for (arm in candidates) {
            val stats = armStats[arm.name] ?: BetaArmStats()
            val sample = sampleBeta(stats.alpha, stats.beta)
            val priorBoost = computeContextPriorBoost(arm, context)
            val repeatPenalty = if (context.recentModeIds.firstOrNull() == arm.targetGameType.name) -0.25 else 0.0
            val score = sample + priorBoost + repeatPenalty

            if (score > bestScore) {
                bestScore = score
                bestArm = arm
            }
        }

        return formatRecommendation(bestArm, context)
    }

    /**
     * Deterministic expected-value ranking helper (useful for reproducible UI/unit checks).
     */
    fun expectedMean(arm: BanditArm): Double {
        val s = armStats[arm.name] ?: BetaArmStats()
        return s.alpha / (s.alpha + s.beta)
    }

    /**
     * Records user feedback on the surfaced Hero card:
     * tapping rewards alpha (+1.0); ignoring/scrolling decays beta (+0.3).
     */
    fun recordImpressionOutcome(arm: BanditArm, tapped: Boolean) {
        val current = armStats[arm.name] ?: BetaArmStats()
        val updated = if (tapped) {
            current.copy(alpha = (current.alpha + 1.0).coerceAtMost(200.0))
        } else {
            current.copy(beta = (current.beta + 0.3).coerceAtMost(200.0))
        }
        armStats[arm.name] = updated
        persistToStorage()
    }

    private fun eligibleArms(context: BanditContext): List<BanditArm> {
        val list = mutableListOf(
            BanditArm.RAPID_MINDSNAP_BLITZ,
            BanditArm.MEMORY_MATRIX_RESET,
            BanditArm.SUDOKU_FLOW,
            BanditArm.CROSS_MATH_FLOW,
            BanditArm.KENKEN_FLOW,
            BanditArm.CHECKERS_SOLO,
        )
        if (!context.dailyCompletedToday) {
            list.add(BanditArm.STREAK_DAILY_WORKOUT)
        }
        if (context.nearbyPeersCount > 0) {
            list.add(BanditArm.SOCIAL_CHECKERS_DUEL)
        }
        return list
    }

    private fun computeContextPriorBoost(arm: BanditArm, context: BanditContext): Double {
        var boost = 0.0
        val isLateNight = context.hourOfDay >= 21 || context.hourOfDay <= 5
        val isEvening = context.hourOfDay in 17..23

        when (arm) {
            BanditArm.SOCIAL_CHECKERS_DUEL -> {
                if (context.nearbyPeersCount > 0) boost += 0.35
                if (context.nearbyPeersCount > 0 && isEvening) boost += 0.15
            }
            BanditArm.STREAK_DAILY_WORKOUT -> {
                if (context.streakDays > 0 && !context.dailyCompletedToday && isLateNight) boost += 0.45
                else if (!context.dailyCompletedToday) boost += 0.15
            }
            BanditArm.RAPID_MINDSNAP_BLITZ -> {
                if (context.sessionDurationMinutes < 2.0f) boost += 0.25
                if (context.fatigueDetected) boost += 0.35
            }
            BanditArm.MEMORY_MATRIX_RESET -> {
                if (context.fatigueDetected) boost += 0.25
            }
            BanditArm.SUDOKU_FLOW,
            BanditArm.CROSS_MATH_FLOW,
            BanditArm.KENKEN_FLOW,
            BanditArm.CHECKERS_SOLO -> {
                if (context.sessionDurationMinutes >= 2.0f && !context.fatigueDetected) boost += 0.10
            }
        }
        return boost
    }

    private fun formatRecommendation(arm: BanditArm, context: BanditContext): HeroRecommendation {
        val peerName = context.nearestPeerName?.takeIf { it.isNotBlank() }
        return when (arm) {
            BanditArm.SOCIAL_CHECKERS_DUEL -> HeroRecommendation(
                arm = arm,
                eyebrow = "HEAD-TO-HEAD",
                title = if (peerName != null) "$peerName is nearby — Play Checkers" else "Challenge a nearby player",
                subtitle = "1v1 Tactical Capture Duel · +30 ELO",
                ctaLabel = "Challenge",
                targetGameType = GameType.CHECKERS,
                isMultiplayer = true,
            )
            BanditArm.STREAK_DAILY_WORKOUT -> HeroRecommendation(
                arm = arm,
                eyebrow = "DAILY WORKOUT",
                title = if (context.streakDays > 0) "Protect your ${context.streakDays}-day streak" else "4-Step Brain Circuit",
                subtitle = "Quick step to lock today's streak · +50 ELO Bonus",
                ctaLabel = "Start Step",
                targetGameType = GameType.CROSS_MATH,
                isMultiplayer = false,
            )
            BanditArm.RAPID_MINDSNAP_BLITZ -> HeroRecommendation(
                arm = arm,
                eyebrow = if (context.fatigueDetected) "QUICK RESET" else "RAPID DRILL",
                title = if (context.fatigueDetected) "Switch to 60s Mindsnap to reset?" else "Mindsnap Blitz",
                subtitle = "Fast 60-second focus burst · +30 ELO",
                ctaLabel = "Play Now",
                targetGameType = GameType.MINDSNAP,
                isMultiplayer = false,
            )
            BanditArm.MEMORY_MATRIX_RESET -> HeroRecommendation(
                arm = arm,
                eyebrow = "RECALL DRILL",
                title = "Memory Matrix",
                subtitle = "Rapid pattern recall · +25 ELO",
                ctaLabel = "Start",
                targetGameType = GameType.MEMORY_MATRIX,
                isMultiplayer = false,
            )
            BanditArm.SUDOKU_FLOW -> HeroRecommendation(
                arm = arm,
                eyebrow = "SUGGESTED NEXT",
                title = "Sudoku",
                subtitle = "Classic logic puzzle · +25 ELO",
                ctaLabel = "Play",
                targetGameType = GameType.SUDOKU_6X6,
                isMultiplayer = false,
            )
            BanditArm.CROSS_MATH_FLOW -> HeroRecommendation(
                arm = arm,
                eyebrow = "SUGGESTED NEXT",
                title = "Cross Math",
                subtitle = "Arithmetic crossword · +20 ELO",
                ctaLabel = "Play",
                targetGameType = GameType.CROSS_MATH,
                isMultiplayer = false,
            )
            BanditArm.KENKEN_FLOW -> HeroRecommendation(
                arm = arm,
                eyebrow = "SUGGESTED NEXT",
                title = "KenKen",
                subtitle = "Arithmetic cages · +25 ELO",
                ctaLabel = "Play",
                targetGameType = GameType.KENKEN,
                isMultiplayer = false,
            )
            BanditArm.CHECKERS_SOLO -> HeroRecommendation(
                arm = arm,
                eyebrow = "STRATEGY DUEL",
                title = "Checkers",
                subtitle = "Tactical capture duel · +30 ELO",
                ctaLabel = "Play",
                targetGameType = GameType.CHECKERS,
                isMultiplayer = false,
            )
        }
    }

    private fun mapRecordToArm(rec: SessionTelemetryRecord): BanditArm {
        return when {
            rec.modeId.contains("CHECKERS", ignoreCase = true) && rec.isMultiplayer -> BanditArm.SOCIAL_CHECKERS_DUEL
            rec.modeId.contains("CHECKERS", ignoreCase = true) -> BanditArm.CHECKERS_SOLO
            rec.modeId.contains("MINDSNAP", ignoreCase = true) -> BanditArm.RAPID_MINDSNAP_BLITZ
            rec.modeId.contains("MEMORY", ignoreCase = true) -> BanditArm.MEMORY_MATRIX_RESET
            rec.modeId.contains("KENKEN", ignoreCase = true) -> BanditArm.KENKEN_FLOW
            rec.modeId.contains("CROSS_MATH", ignoreCase = true) -> BanditArm.CROSS_MATH_FLOW
            else -> BanditArm.SUDOKU_FLOW
        }
    }

    /**
     * Pure-Kotlin Beta distribution sampler using Marsaglia-Tsang Gamma approximation.
     */
    private fun sampleBeta(alpha: Double, beta: Double): Double {
        val x = sampleGamma(alpha.coerceAtLeast(0.1))
        val y = sampleGamma(beta.coerceAtLeast(0.1))
        val sum = x + y
        return if (sum <= 0.0) 0.5 else (x / sum).coerceIn(0.0, 1.0)
    }

    private fun sampleGamma(shape: Double): Double {
        if (shape < 1.0) {
            val u = random.nextDouble().coerceIn(1e-9, 1.0 - 1e-9)
            return sampleGamma(shape + 1.0) * u.pow(1.0 / shape)
        }
        val d = shape - 1.0 / 3.0
        val c = 1.0 / sqrt(9.0 * d)
        while (true) {
            val z = nextGaussian()
            val v = (1.0 + c * z)
            if (v <= 0.0) continue
            val v3 = v * v * v
            val u = random.nextDouble().coerceIn(1e-9, 1.0 - 1e-9)
            if (u < 1.0 - 0.0331 * z * z * z * z) return d * v3
            if (ln(u) < 0.5 * z * z + d * (1.0 - v3 + ln(v3))) return d * v3
        }
    }

    private fun nextGaussian(): Double {
        val u1 = random.nextDouble().coerceIn(1e-9, 1.0 - 1e-9)
        val u2 = random.nextDouble().coerceIn(1e-9, 1.0 - 1e-9)
        return sqrt(-2.0 * ln(u1)) * kotlin.math.cos(2.0 * kotlin.math.PI * u2)
    }

    companion object {
        const val STORAGE_KEY = "ml_intent_bandit_v1"
    }
}
