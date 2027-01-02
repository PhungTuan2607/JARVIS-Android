package com.jarvis.mobile.core.telemetry

import org.junit.Assert.assertTrue
import org.junit.Test

class LatencyTracerTest {

    @Test
    fun `formatSummary reports all pipeline deltas`() {
        val marks = mapOf(
            LatencyTracer.Milestone.SPEECH_END to 1000L,
            LatencyTracer.Milestone.STT_TEXT_READY to 1400L,
            LatencyTracer.Milestone.LLM_REQUEST_SENT to 1450L,
            LatencyTracer.Milestone.LLM_FIRST_TOKEN to 2150L,
            LatencyTracer.Milestone.TTS_START to 2250L,
            LatencyTracer.Milestone.TTS_END to 4250L
        )
        val line = LatencyTracer.formatSummary(turnId = 7L, marks = marks)
        assertTrue(line.contains("turn=7"))
        assertTrue(line.contains("stt=400ms"))
        assertTrue(line.contains("llm_ttft=700ms"))
        assertTrue(line.contains("to_tts=100ms"))
        assertTrue(line.contains("tts=2000ms"))
        assertTrue(line.contains("total=3250ms"))
    }
}
