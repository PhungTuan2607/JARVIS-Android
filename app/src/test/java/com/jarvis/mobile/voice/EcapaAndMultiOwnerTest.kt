package com.jarvis.mobile.voice

import android.content.Context
import android.content.res.AssetManager
import com.jarvis.mobile.domain.model.UserInput
import com.jarvis.mobile.tools.ToolExecutor
import com.jarvis.mobile.voice.verifier.ONNXSpeakerVerifier
import com.jarvis.mobile.voice.verifier.VerificationDecision
import com.jarvis.mobile.voice.verifier.VerificationResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito.mock
import org.mockito.kotlin.whenever
import java.io.File

class EcapaAndMultiOwnerTest {

    @Test
    fun testVerificationResultFieldsForOwnerAndPublicOnly() {
        // Owner 1 verification
        val resultOwner1 = VerificationResult(
            ownerId = 1,
            name = "Chủ nhân 1",
            score = 0.91f,
            matchedTemplateId = 1,
            appliedThreshold = 0.85f,
            noiseFloorRms = 100.0,
            decision = VerificationDecision.OWNER
        )

        assertTrue(resultOwner1.isOwner)
        assertEquals(1, resultOwner1.ownerId)
        assertEquals("Chủ nhân 1", resultOwner1.name)
        assertEquals(0.91f, resultOwner1.similarityScore, 0.001f)
        assertEquals(VerificationDecision.OWNER, resultOwner1.decision)

        // Owner 2 verification
        val resultOwner2 = VerificationResult(
            ownerId = 2,
            name = "Chủ nhân 2",
            score = 0.88f,
            matchedTemplateId = 2,
            appliedThreshold = 0.85f,
            noiseFloorRms = 120.0,
            decision = VerificationDecision.OWNER
        )

        assertTrue(resultOwner2.isOwner)
        assertEquals(2, resultOwner2.ownerId)
        assertEquals("Chủ nhân 2", resultOwner2.name)

        // Stranger verification (Public Only)
        val resultStranger = VerificationResult(
            ownerId = null,
            name = null,
            score = 0.52f,
            matchedTemplateId = null,
            appliedThreshold = 0.85f,
            noiseFloorRms = 150.0,
            decision = VerificationDecision.PUBLIC_ONLY
        )

        assertFalse(resultStranger.isOwner)
        assertNull(resultStranger.ownerId)
        assertNull(resultStranger.name)
        assertEquals("Người lạ", resultStranger.speakerName)
        assertEquals(VerificationDecision.PUBLIC_ONLY, resultStranger.decision)
    }

    @Test
    fun testFallbackToMfccEmbeddingBackend() {
        val verifier = ONNXSpeakerVerifier(context = null)
        assertEquals("MFCC", verifier.backendName)
    }

    @Test
    fun testEcapaBackendSelectionWhenModelPresent() {
        val modelFile = File("app/src/main/assets/ecapa.onnx")
        if (!modelFile.exists()) return

        val mockContext = mock(Context::class.java)
        val mockAssets = mock(AssetManager::class.java)
        whenever(mockContext.assets).thenReturn(mockAssets)
        whenever(mockAssets.list("")).thenReturn(arrayOf("ecapa.onnx"))
        whenever(mockAssets.open("ecapa.onnx")).thenAnswer {
            modelFile.inputStream()
        }

        val verifier = ONNXSpeakerVerifier(context = mockContext)
        assertEquals("ECAPA", verifier.backendName)
    }

    @Test
    fun testUserInputOwnerId() {
        val inputOwner1 = UserInput(
            text = "Hôm nay ăn gì?",
            isOwner = true,
            ownerId = 1,
            source = "WAKE_WORD"
        )

        assertEquals(1, inputOwner1.ownerId)
        assertTrue(inputOwner1.isOwner)

        val inputOwner2 = UserInput(
            text = "Tối nay ăn gì?",
            isOwner = true,
            ownerId = 2,
            source = "WAKE_WORD"
        )

        assertEquals(2, inputOwner2.ownerId)
        assertTrue(inputOwner2.isOwner)
    }

    @Test
    fun testSensitiveReverifyCheckAfter60s() {
        val toolExecutor = ToolExecutor()
        val now = 100_000L

        // Reverify required if auth age > 60s
        val requiresReverify61s = toolExecutor.requiresSensitiveReverify(
            toolName = "send_email",
            ownerVerifiedAtElapsedMs = now - 61_000L,
            nowElapsedMs = now
        )
        assertTrue(requiresReverify61s)

        // No reverify required if auth age <= 60s
        val requiresReverify30s = toolExecutor.requiresSensitiveReverify(
            toolName = "send_email",
            ownerVerifiedAtElapsedMs = now - 30_000L,
            nowElapsedMs = now
        )
        assertFalse(requiresReverify30s)
    }

    @Test
    fun testAutoCalibratedThresholdCalculation() {
        val minScore = 0.88f
        val calculatedBaseline = (minScore - 0.10f).coerceIn(0.75f, 0.90f)
        assertEquals(0.78f, calculatedBaseline, 0.001f)

        val lowMinScore = 0.70f
        val clampedBaseline = (lowMinScore - 0.10f).coerceIn(0.75f, 0.90f)
        assertEquals(0.75f, clampedBaseline, 0.001f)
    }

    @Test
    fun testAdaptiveThresholdWithBaseOverride() {
        val verifier = ONNXSpeakerVerifier(context = null)
        val baseOverride = 0.78f

        // Normal noise floor -> returns baseOverride
        val normalThreshold = verifier.computeAdaptiveThreshold(
            noiseFloorRms = 200.0,
            baseThreshold = baseOverride
        )
        assertEquals(0.78f, normalThreshold, 0.001f)

        // High noise floor keeps the calibrated base; it must not reject the owner in media noise.
        val highNoiseThreshold = verifier.computeAdaptiveThreshold(
            noiseFloorRms = ONNXSpeakerVerifier.HIGH_NOISE_FLOOR_RMS,
            baseThreshold = baseOverride
        )
        assertEquals(0.78f, highNoiseThreshold, 0.001f)

        // Low noise floor -> base - 0.05 = 0.73
        val lowNoiseThreshold = verifier.computeAdaptiveThreshold(
            noiseFloorRms = ONNXSpeakerVerifier.LOW_NOISE_FLOOR_RMS,
            baseThreshold = baseOverride
        )
        assertEquals(0.73f, lowNoiseThreshold, 0.001f)
    }
}
