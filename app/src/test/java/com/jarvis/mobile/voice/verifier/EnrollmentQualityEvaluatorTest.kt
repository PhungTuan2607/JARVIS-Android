package com.jarvis.mobile.voice.verifier

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EnrollmentQualityEvaluatorTest {

    @Test
    fun dbfsAndNoiseEnvironmentClassification() {
        assertEquals(-96.0, EnrollmentQualityEvaluator.computeDbfs(0.0), 0.1)
        assertTrue(EnrollmentQualityEvaluator.computeDbfs(1000.0) in -31.0..-30.0)
        assertEquals(
            EnrollmentQualityEvaluator.NoiseEnvironment.QUIET,
            EnrollmentQualityEvaluator.evaluateNoiseEnvironment(50.0)
        )
        assertEquals(
            EnrollmentQualityEvaluator.NoiseEnvironment.MODERATE,
            EnrollmentQualityEvaluator.evaluateNoiseEnvironment(300.0)
        )
        assertEquals(
            EnrollmentQualityEvaluator.NoiseEnvironment.NOISY,
            EnrollmentQualityEvaluator.evaluateNoiseEnvironment(1000.0)
        )
    }

    @Test
    fun transcriptMatchAcceptsVietnamesePhoneticJarvis() {
        val result = EnrollmentQualityEvaluator.evaluateTranscriptMatch(
            expectedPhrase = "Hey Jarvis",
            recognizedText = "hey gia vít"
        )
        assertTrue(result.isMatch)
        assertEquals(1.0, result.matchRatio, 0.01)

        val mismatch = EnrollmentQualityEvaluator.evaluateTranscriptMatch(
            expectedPhrase = "Hey Jarvis",
            recognizedText = "mở nhạc đi"
        )
        assertFalse(mismatch.isMatch)
    }
}
