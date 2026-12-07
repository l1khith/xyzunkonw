package com.splitsignal.core.domain.ml

import com.splitsignal.core.domain.DiscoveredPeer
import com.splitsignal.core.domain.FriendRecord
import com.splitsignal.core.domain.LocalStorageProvider
import com.splitsignal.core.domain.telemetry.TelemetryOutcome
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.math.exp

@Serializable
enum class SocialInteractionState {
    PLAYED_SOLO,
    PLAYED_DUEL,
    CHATTED,
    SHARED_FILE,
}

@Serializable
data class PeerInteractionStats(
    val peerUserId: String,
    val lastInteractionMs: Long = 0L,
    val interactionCount: Int = 0,
    val duelWins: Int = 0,
    val sharedCount: Int = 0,
)

enum class SocialSuggestionType {
    CHALLENGE_WITH_SEED,
    SHARE_MATCH_SUMMARY,
    REMATCH_PEER,
}

/**
 * 1-tap contextual pill surfaced inside the Peak-End reward modal or DirectChat.
 */
data class SocialActionSuggestion(
    val type: SocialSuggestionType,
    val peerUserId: String,
    val peerDisplayName: String,
    val pillLabel: String,
)

@Serializable
data class SocialMarkovStorageState(
    val transitions: Map<String, Map<String, Int>> = emptyMap(),
    val peerStats: Map<String, PeerInteractionStats> = emptyMap(),
)

/**
 * Model 3: Smart Social & File-Share Intent Predictor.
 *
 * Uses a First-Order Markov Transition Matrix between Play -> Chat -> Share
 * combined with Recency-Frequency (RF) peer affinity scoring to convert post-game peaks
 * into immediate peer-to-peer challenges or scorecard shares.
 */
class SocialIntentPredictor(
    private val storage: LocalStorageProvider? = null,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val transitionMatrix = mutableMapOf<String, MutableMap<String, Int>>()
    private val peerAffinity = mutableMapOf<String, PeerInteractionStats>()

    init {
        loadFromStorage()
    }

    private fun loadFromStorage() {
        val raw = storage?.readText(STORAGE_KEY) ?: return
        val decoded = runCatching {
            json.decodeFromString<SocialMarkovStorageState>(raw)
        }.getOrNull() ?: return

        transitionMatrix.clear()
        decoded.transitions.forEach { (from, toMap) ->
            transitionMatrix[from] = toMap.toMutableMap()
        }
        peerAffinity.clear()
        peerAffinity.putAll(decoded.peerStats)
    }

    private fun persistToStorage() {
        val s = storage ?: return
        val payload = SocialMarkovStorageState(
            transitions = transitionMatrix.mapValues { it.value.toMap() },
            peerStats = peerAffinity.toMap(),
        )
        val encoded = runCatching { json.encodeToString(payload) }.getOrNull() ?: return
        s.writeText(STORAGE_KEY, encoded)
    }

    /**
     * Updates Markov transition counts and Recency-Frequency affinity score for [peerUserId].
     */
    fun recordTransition(
        peerUserId: String?,
        fromState: SocialInteractionState,
        toState: SocialInteractionState,
        timestampMs: Long,
    ) {
        val fromKey = fromState.name
        val toKey = toState.name
        val row = transitionMatrix.getOrPut(fromKey) { mutableMapOf() }
        row[toKey] = (row[toKey] ?: 0) + 1

        if (!peerUserId.isNullOrBlank()) {
            val prev = peerAffinity[peerUserId] ?: PeerInteractionStats(peerUserId = peerUserId)
            peerAffinity[peerUserId] = prev.copy(
                lastInteractionMs = maxOf(prev.lastInteractionMs, timestampMs),
                interactionCount = prev.interactionCount + 1,
                sharedCount = if (toState == SocialInteractionState.SHARED_FILE) prev.sharedCount + 1 else prev.sharedCount,
            )
        }
        persistToStorage()
    }

    /**
     * Computes transition probability P(toState | fromState) with Laplace smoothing.
     */
    fun transitionProbability(
        fromState: SocialInteractionState,
        toState: SocialInteractionState,
    ): Double {
        val row = transitionMatrix[fromState.name].orEmpty()
        val total = row.values.sum() + SocialInteractionState.entries.size
        val count = (row[toState.name] ?: 0) + 1
        return count.toDouble() / total.toDouble()
    }

    /**
     * Ranks nearby/known peers by Recency-Frequency score and predicts the highest-converting
     * 1-tap social action pill after finishing a round.
     */
    fun predictPostGameAction(
        isMultiplayer: Boolean,
        outcome: TelemetryOutcome,
        nearbyPeers: List<DiscoveredPeer>,
        friends: List<FriendRecord>,
        nowMs: Long,
    ): SocialActionSuggestion? {
        if (nearbyPeers.isEmpty() && friends.isEmpty()) return null

        val topPeer = selectBestPeer(nearbyPeers, friends, nowMs) ?: return null
        val fromState = if (isMultiplayer) SocialInteractionState.PLAYED_DUEL else SocialInteractionState.PLAYED_SOLO

        val pChat = transitionProbability(fromState, SocialInteractionState.CHATTED)
        val pShare = transitionProbability(fromState, SocialInteractionState.SHARED_FILE)
        val pRematch = transitionProbability(fromState, SocialInteractionState.PLAYED_DUEL)

        return when {
            isMultiplayer && outcome == TelemetryOutcome.LOSS && pRematch >= pShare -> SocialActionSuggestion(
                type = SocialSuggestionType.REMATCH_PEER,
                peerUserId = topPeer.first,
                peerDisplayName = topPeer.second,
                pillLabel = "Rematch ${topPeer.second}",
            )
            !isMultiplayer && outcome == TelemetryOutcome.WIN && nearbyPeers.isNotEmpty() -> SocialActionSuggestion(
                type = SocialSuggestionType.CHALLENGE_WITH_SEED,
                peerUserId = topPeer.first,
                peerDisplayName = topPeer.second,
                pillLabel = "Send seed challenge to ${topPeer.second}",
            )
            pShare >= pChat || outcome == TelemetryOutcome.WIN -> SocialActionSuggestion(
                type = SocialSuggestionType.SHARE_MATCH_SUMMARY,
                peerUserId = topPeer.first,
                peerDisplayName = topPeer.second,
                pillLabel = "Share match summary with ${topPeer.second}",
            )
            else -> SocialActionSuggestion(
                type = SocialSuggestionType.CHALLENGE_WITH_SEED,
                peerUserId = topPeer.first,
                peerDisplayName = topPeer.second,
                pillLabel = "Challenge ${topPeer.second}",
            )
        }
    }

    private fun selectBestPeer(
        nearbyPeers: List<DiscoveredPeer>,
        friends: List<FriendRecord>,
        nowMs: Long,
    ): Pair<String, String>? {
        val candidates = mutableMapOf<String, String>()
        nearbyPeers.forEach { candidates[it.userId] = it.displayName }
        if (candidates.isEmpty()) {
            friends.forEach { candidates[it.userId] = it.displayName }
        }
        if (candidates.isEmpty()) return null

        val nearbyIds = nearbyPeers.map { it.userId }.toSet()
        return candidates.entries.maxByOrNull { (id, _) ->
            val stats = peerAffinity[id]
            val ageHours = if (stats != null && stats.lastInteractionMs > 0L) {
                ((nowMs - stats.lastInteractionMs).coerceAtLeast(0L) / 3_600_000.0)
            } else 48.0
            val recencyScore = exp(-ageHours / 24.0)
            val freqScore = (stats?.interactionCount ?: 0) * 0.2
            val nearbyBoost = if (id in nearbyIds) 1.5 else 0.0
            nearbyBoost + recencyScore + freqScore
        }?.let { it.key to it.value }
    }

    companion object {
        const val STORAGE_KEY = "ml_social_predictor_v1"
    }
}
