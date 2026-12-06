package com.splitsignal.core.domain

import com.splitsignal.core.domain.ml.BanditArm
import com.splitsignal.core.domain.ml.BanditContext
import com.splitsignal.core.domain.ml.FlowDifficultyRegressor
import com.splitsignal.core.domain.ml.IntentBanditEngine
import com.splitsignal.core.domain.ml.SocialActionSuggestion
import com.splitsignal.core.domain.ml.SocialIntentPredictor
import com.splitsignal.core.domain.ml.SocialInteractionState
import com.splitsignal.core.domain.ml.SocialSuggestionType
import com.splitsignal.core.domain.telemetry.SessionTelemetryRecord
import com.splitsignal.core.domain.telemetry.TelemetryOutcome
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class OnDeviceMlModelsTest {

    @Test
    fun flowDifficultyRegressorAdaptsDifficultyAndDetectsFatigue() {
        val storage = InMemoryLocalStorageProvider()
        val regressor = FlowDifficultyRegressor(storage)
        val initialDiff = regressor.getModelState("SUDOKU_6X6").currentTargetDifficulty

        // Rapid flawless win increases target difficulty
        regressor.update(
            SessionTelemetryRecord(
                id = "1",
                sessionId = "S1",
                userId = "KMP-1",
                timestampMs = 1000L,
                modeId = "SUDOKU_6X6",
                isMultiplayer = false,
                targetDifficulty = initialDiff,
                solveDurationMs = 30_000L,
                targetParMs = 90_000L,
                mistakeCount = 0,
                avgHesitationMs = 900L,
                nearbyPeersCount = 0,
                outcome = TelemetryOutcome.WIN,
            ),
            sessionLengthMinutes = 3f,
        )
        val raisedDiff = regressor.getModelState("SUDOKU_6X6").currentTargetDifficulty
        assertTrue(raisedDiff > initialDiff, "Expected difficulty to rise on rapid flawless win")

        // Fatigue detection after 12+ min and high hesitation
        val fatigueRec = regressor.predictFlowRecommendation(
            modeId = "SUDOKU_6X6",
            sessionLengthMinutes = 14f,
            currentHesitationMs = 5200L,
        )
        assertTrue(fatigueRec.fatigueDetected)
        assertTrue(fatigueRec.suggestReflexReset)
        assertTrue(fatigueRec.easeConstraints)
        assertTrue(fatigueRec.targetDifficulty < raisedDiff)

        // Fresh session has no fatigue
        val freshRec = regressor.predictFlowRecommendation(
            modeId = "SUDOKU_6X6",
            sessionLengthMinutes = 2f,
            currentHesitationMs = 1000L,
        )
        assertFalse(freshRec.fatigueDetected)
    }

    @Test
    fun intentBanditStrictlyUsesEnabledGamesAndUpdatesBetaWeights() {
        val storage = InMemoryLocalStorageProvider()
        val bandit = IntentBanditEngine(storage, Random(42))

        val allowedGameTypes = setOf(
            GameType.SUDOKU_6X6,
            GameType.SUDOKU_9X9,
            GameType.CROSS_MATH,
            GameType.KENKEN,
            GameType.MINDSNAP,
            GameType.MEMORY_MATRIX,
            GameType.CHECKERS,
        )

        val ctxWithPeer = BanditContext(
            hourOfDay = 19,
            sessionDurationMinutes = 1.5f,
            nearbyPeersCount = 1,
            nearestPeerName = "Marcus",
            streakDays = 2,
            dailyCompletedToday = false,
        )
        val rec = bandit.recommendHeroAction(ctxWithPeer)
        assertTrue(rec.targetGameType in allowedGameTypes)

        val initialMean = bandit.expectedMean(BanditArm.SOCIAL_CHECKERS_DUEL)
        bandit.recordImpressionOutcome(BanditArm.SOCIAL_CHECKERS_DUEL, tapped = true)
        val boostedMean = bandit.expectedMean(BanditArm.SOCIAL_CHECKERS_DUEL)
        assertTrue(boostedMean > initialMean, "Tapping Hero card must increase alpha and expected mean")

        // Ignoring decays expected mean
        bandit.recordImpressionOutcome(BanditArm.RAPID_MINDSNAP_BLITZ, tapped = false)
        assertTrue(bandit.expectedMean(BanditArm.RAPID_MINDSNAP_BLITZ) < 0.5)

        // Verify persistence across reload
        val reloaded = IntentBanditEngine(storage, Random(42))
        assertEquals(boostedMean, reloaded.expectedMean(BanditArm.SOCIAL_CHECKERS_DUEL), 1e-6)
    }

    @Test
    fun socialIntentPredictorRanksNearbyPeerAndTracksTransitions() {
        val storage = InMemoryLocalStorageProvider()
        val predictor = SocialIntentPredictor(storage)

        predictor.recordTransition(
            peerUserId = "KMP-MARCUS",
            fromState = SocialInteractionState.PLAYED_SOLO,
            toState = SocialInteractionState.SHARED_FILE,
            timestampMs = 10_000L,
        )
        val pShare = predictor.transitionProbability(
            SocialInteractionState.PLAYED_SOLO,
            SocialInteractionState.SHARED_FILE,
        )
        val pChat = predictor.transitionProbability(
            SocialInteractionState.PLAYED_SOLO,
            SocialInteractionState.CHATTED,
        )
        assertTrue(pShare > pChat)

        val nearby = listOf(
            DiscoveredPeer(
                userId = "KMP-MARCUS",
                displayName = "Marcus",
                hostIp = "192.168.1.50",
                ktorPort = 9090,
                status = PeerStatus.ONLINE,
                elo = 1400,
            ),
        )
        val suggestion: SocialActionSuggestion? = predictor.predictPostGameAction(
            isMultiplayer = false,
            outcome = TelemetryOutcome.WIN,
            nearbyPeers = nearby,
            friends = emptyList(),
            nowMs = 11_000L,
        )
        assertNotNull(suggestion)
        assertEquals("KMP-MARCUS", suggestion.peerUserId)
        assertEquals(SocialSuggestionType.CHALLENGE_WITH_SEED, suggestion.type)
    }
}
