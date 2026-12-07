package com.splitsignal.core.domain.telemetry

import kotlinx.serialization.Serializable

/**
 * Outcome of a single recorded round or match in [SessionTelemetryRecord].
 */
@Serializable
enum class TelemetryOutcome {
    WIN,
    LOSS,
    ABANDON,
    TIMEOUT,
}

/**
 * Persisted row inside the `session_telemetry_logs` local table.
 * Captures player ID, game mode, continuous difficulty target, solve/mistake performance,
 * hesitation latency, and local peer context.
 */
@Serializable
data class SessionTelemetryRecord(
    val id: String,
    val sessionId: String,
    val userId: String = "",
    val timestampMs: Long,
    val modeId: String,
    val isMultiplayer: Boolean,
    val targetDifficulty: Float,
    val solveDurationMs: Long,
    val targetParMs: Long,
    val mistakeCount: Int,
    val avgHesitationMs: Long,
    val nearbyPeersCount: Int,
    val outcome: TelemetryOutcome,
    val eloDelta: Int = 0,
    val isSynced: Boolean = false,
)
