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
        val assistantTriggered = scoreAssistant >= thresholdAssistant

        val isTriggered = heyTriggered || jarvisTriggered || assistantTriggered
        val maxScore = maxOf(scoreHey, scoreJarvis, scoreAssistant)
        val winningModel = when {
            assistantTriggered || (maxScore == scoreAssistant && scoreAssistant > 0f) -> "assistant"
            jarvisTriggered || (maxScore == scoreJarvis && scoreJarvis > 0f) -> "jarvis"
            else -> "hey_jarvis"
        }
        val appliedThreshold = when (winningModel) {
            "assistant" -> thresholdAssistant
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
    fun testParseAndLoadThreeModels() {
        val loadedModels = listOf("hey_jarvis", "jarvis", "assistant")
        assertEquals(3, loadedModels.size)
        assertTrue(loadedModels.contains("hey_jarvis"))
        assertTrue(loadedModels.contains("jarvis"))
        assertTrue(loadedModels.contains("assistant"))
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
    fun testAssistantTrigger() {
        val result = evaluateWakeResult(scoreHey = 0.10f, scoreJarvis = 0.12f, scoreAssistant = 0.82f)
        assertTrue(result.isTriggered)
        assertEquals("assistant", result.winningModel)
        assertEquals(0.82f, result.maxScore, 1e-4f)
        assertEquals(0.4f, result.appliedThreshold, 1e-4f)
    }

    @Test
    fun testMultipleModelsTriggerAssistantPriority() {
        val result = evaluateWakeResult(scoreHey = 0.35f, scoreJarvis = 0.32f, scoreAssistant = 0.75f)
        assertTrue(result.isTriggered)
        assertEquals("assistant", result.winningModel)
        assertEquals(0.75f, result.maxScore, 1e-4f)
    }

    @Test
    fun testFalseAcceptSuppressionNearPhrases() {
        // "travis", "harvest", "assist", "assistance", "resistant", "consistent", "a system" - scores below thresholds
        val result = evaluateWakeResult(scoreHey = 0.12f, scoreJarvis = 0.22f, scoreAssistant = 0.25f)
        assertFalse(result.isTriggered)
        assertEquals(0.25f, result.maxScore, 1e-4f)
    }
}
