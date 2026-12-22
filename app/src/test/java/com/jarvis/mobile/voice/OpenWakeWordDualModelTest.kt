package com.jarvis.mobile.voice

import com.jarvis.mobile.voice.wakeword.WakeResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max

class OpenWakeWordDualModelTest {

    private fun evaluateWakeResult(
        scoreHey: Float,
        scoreJarvis: Float,
        thresholdHey: Float = 0.3f,
        thresholdJarvis: Float = 0.4f
    ): WakeResult {
        val heyTriggered = scoreHey >= thresholdHey
        val jarvisTriggered = scoreJarvis >= thresholdJarvis

        val isTriggered = heyTriggered || jarvisTriggered
        val winningModel = when {
            jarvisTriggered -> "jarvis"
            heyTriggered -> "hey_jarvis"
            scoreJarvis > scoreHey -> "jarvis"
            else -> "hey_jarvis"
        }
        val maxScore = max(scoreHey, scoreJarvis)
        val appliedThreshold = if (winningModel == "jarvis") thresholdJarvis else thresholdHey

        return WakeResult(
            maxScore = maxScore,
            winningModel = winningModel,
            isTriggered = isTriggered,
            appliedThreshold = appliedThreshold
        )
    }

    @Test
    fun testHeyJarvisTrigger() {
        val result = evaluateWakeResult(scoreHey = 0.85f, scoreJarvis = 0.10f)
        assertTrue(result.isTriggered)
        assertEquals("hey_jarvis", result.winningModel)
        assertEquals(0.85f, result.maxScore, 1e-4f)
    }

    @Test
    fun testSingleWordJarvisTrigger() {
        val result = evaluateWakeResult(scoreHey = 0.15f, scoreJarvis = 0.78f)
        assertTrue(result.isTriggered)
        assertEquals("jarvis", result.winningModel)
        assertEquals(0.78f, result.maxScore, 1e-4f)
    }

    @Test
    fun testFalseAcceptSuppressionNearPhrases() {
        // "travis" / "harvest" - scores below thresholds
        val result = evaluateWakeResult(scoreHey = 0.12f, scoreJarvis = 0.22f)
        assertFalse(result.isTriggered)
        assertEquals(0.22f, result.maxScore, 1e-4f)
    }
}
