package com.jarvis.mobile.voice

import com.jarvis.mobile.policy.Decision
import com.jarvis.mobile.policy.PolicyEngine
import com.jarvis.mobile.voice.verifier.VerificationDecision
import com.jarvis.mobile.voice.verifier.VerificationReason
import com.jarvis.mobile.voice.verifier.VerificationResult
import com.jarvis.mobile.voice.verifier.ONNXSpeakerVerifier
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

class SpeakerVerifierTest {

    private fun calculateCosineSimilarity(vectorA: FloatArray, vectorB: FloatArray): Float {
        if (vectorA.size != vectorB.size || vectorA.isEmpty()) return 0f

        var dotProduct = 0f
        var normA = 0f
        var normB = 0f

        for (i in vectorA.indices) {
            dotProduct += vectorA[i] * vectorB[i]
            normA += vectorA[i] * vectorA[i]
            normB += vectorB[i] * vectorB[i]
        }

        val denominator = (sqrt(normA) * sqrt(normB))
        return if (denominator > 0f) (dotProduct / denominator) else 0f
    }

    @Test
    fun testCosineSimilarityIdenticalVectors() {
        val vectorA = floatArrayOf(0.5f, 0.5f, 0.5f, 0.5f)
        val vectorB = floatArrayOf(0.5f, 0.5f, 0.5f, 0.5f)

        val similarity = calculateCosineSimilarity(vectorA, vectorB)
        assertEquals(1.0f, similarity, 0.001f)
    }

    @Test
    fun testCosineSimilarityOrthogonalVectors() {
        val vectorA = floatArrayOf(1.0f, 0.0f)
        val vectorB = floatArrayOf(0.0f, 1.0f)

        val similarity = calculateCosineSimilarity(vectorA, vectorB)
        assertEquals(0.0f, similarity, 0.001f)
    }

    @Test
    fun testPolicyEngineSpeakerVerificationThresholds() {
        val policyEngine = PolicyEngine()

        // 1. High Score Owner (>= 0.75): Full access allowed
        val ownerDecision = policyEngine.evaluateWithSpeakerVerification(
            toolName = "list_notes",
            similarityScore = 0.82f,
            isOwner = true
        )
        assertEquals(Decision.ALLOW, ownerDecision)

        // 2. Moderate Score (< 0.75) for Personal Data Tool: Elevated requirement (PIN / Biometric)
        val moderatePersonalDecision = policyEngine.evaluateWithSpeakerVerification(
            toolName = "list_notes",
            similarityScore = 0.65f,
            isOwner = true,
            isPinVerified = false
        )
        assertEquals(Decision.CONFIRM_REQUIRED, moderatePersonalDecision)

        // 3. Moderate Score (< 0.75) for Public Tool (Weather, Time): Allowed
        val publicDecision = policyEngine.evaluateWithSpeakerVerification(
            toolName = "get_weather",
            similarityScore = 0.65f,
            isOwner = true,
            isPinVerified = false
        )
        assertEquals(Decision.ALLOW, publicDecision)

        // 4. Moderate Score with PIN Verified: Full access allowed
        val pinVerifiedDecision = policyEngine.evaluateWithSpeakerVerification(
            toolName = "list_notes",
            similarityScore = 0.65f,
            isOwner = true,
            isPinVerified = true
        )
        assertEquals(Decision.ALLOW, pinVerifiedDecision)
    }

    @Test
    fun testVerificationResultShortAndTimeoutFlags() {
        val shortResult = VerificationResult(
            decision = VerificationDecision.PUBLIC_ONLY,
            score = 0f,
            isTooShort = true
        )
        assertTrue(shortResult.isTooShort)
        assertFalse(shortResult.isOwner)

        val timeoutResult = VerificationResult(
            decision = VerificationDecision.PUBLIC_ONLY,
            score = 0f,
            isTimedOut = true
        )
        assertTrue(timeoutResult.isTimedOut)
        assertFalse(timeoutResult.isOwner)
    }

    @Test
    fun testTooShortVerificationCarriesObservabilityReasonWithoutChangingDecision() = runBlocking {
        val verifier = ONNXSpeakerVerifier(context = null)
        val pcm = List(10) { ByteArray(1000) }

        val result = verifier.verifySpeaker(pcm, System.currentTimeMillis())

        assertTrue(result.isTooShort)
        assertEquals(VerificationReason.TOO_SHORT, result.reason)
        assertEquals(10_000, result.audioBytes)
        assertEquals(312L, result.audioDurationMs)
        assertEquals("MFCC", result.backend)
        assertEquals(VerificationDecision.PUBLIC_ONLY, result.decision)
        assertFalse(result.isOwner)
        assertEquals(0f, result.score, 0.0001f)
    }
}
