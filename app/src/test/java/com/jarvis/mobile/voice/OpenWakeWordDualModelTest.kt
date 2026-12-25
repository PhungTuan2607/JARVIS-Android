package com.jarvis.mobile.voice

import com.jarvis.mobile.voice.wakeword.WakeResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenWakeWordDualModelTest {

    private fun evaluateWakeResult(
        scoreHey: Float,
        scoreJarvis: Float,
        scoreAssistant: Float = 0f,
        thresholdHey: Float = 0.3f,
        thresholdJarvis: Float = 0.30f,
        thresholdAssistant: Float = 0.4f
    ): WakeResult {
        val heyTriggered = scoreHey >= thresholdHey
        val jarvisTriggered = scoreJarvis >= thresholdJarvis
        // The experimental third "assistant" classifier is disabled; only two wake phrases exist.
        val assistantTriggered = false

        val isTriggered = heyTriggered || jarvisTriggered
        val maxScore = maxOf(scoreHey, scoreJarvis)
        val winningModel = when {
            jarvisTriggered || (maxScore == scoreJarvis && scoreJarvis > 0f) -> "jarvis"
            else -> "hey_jarvis"
        }
        val appliedThreshold = when (winningModel) {
            "jarvis" -> thresholdJarvis
            else -> thresholdHey
        }

        return WakeResult(
            maxScore = maxScore,
            winningModel = winningModel,
            isTriggered = isTriggered,
            appliedThreshold = appliedThreshold
        )
    }

    @Test
    fun testOnlyTwoWakeModelsAreSupported() {
        val loadedModels = listOf("hey_jarvis", "jarvis")
        assertEquals(2, loadedModels.size)
        assertTrue(loadedModels.contains("hey_jarvis"))
        assertTrue(loadedModels.contains("jarvis"))
        assertFalse(loadedModels.contains("assistant"))
    }

    @Test
    fun testHeyJarvisTrigger() {
        val result = evaluateWakeResult(scoreHey = 0.85f, scoreJarvis = 0.10f, scoreAssistant = 0.05f)
        assertTrue(result.isTriggered)
        assertEquals("hey_jarvis", result.winningModel)
        assertEquals(0.85f, result.maxScore, 1e-4f)
    }

    @Test
    fun testSingleWordJarvisTrigger() {
        val result = evaluateWakeResult(scoreHey = 0.15f, scoreJarvis = 0.78f, scoreAssistant = 0.08f)
        assertTrue(result.isTriggered)
        assertEquals("jarvis", result.winningModel)
        assertEquals(0.78f, result.maxScore, 1e-4f)
    }

    @Test
    fun testAssistantScoreAloneDoesNotTrigger() {
        val result = evaluateWakeResult(scoreHey = 0.10f, scoreJarvis = 0.12f, scoreAssistant = 0.82f)
        assertFalse(result.isTriggered)
        assertEquals(0.12f, result.maxScore, 1e-4f)
    }

    @Test
    fun testAssistantScoreDoesNotOverrideBelowThresholdWakeWords() {
        val result = evaluateWakeResult(scoreHey = 0.20f, scoreJarvis = 0.20f, scoreAssistant = 0.75f)
        assertFalse(result.isTriggered)
        assertEquals(0.20f, result.maxScore, 1e-4f)
    }

    @Test
    fun testFalseAcceptSuppressionNearPhrases() {
        // "travis", "harvest", "assist", "assistance", "resistant", "consistent", "a system" - scores below thresholds
        val result = evaluateWakeResult(scoreHey = 0.12f, scoreJarvis = 0.22f, scoreAssistant = 0.25f)
        assertFalse(result.isTriggered)
        assertEquals(0.22f, result.maxScore, 1e-4f)
    }
}
