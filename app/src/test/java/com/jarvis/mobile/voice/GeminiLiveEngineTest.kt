package com.jarvis.mobile.voice

import com.jarvis.mobile.voice.live.GeminiLiveEngine
import org.junit.Assert.assertFalse
import org.junit.Test

class GeminiLiveEngineTest {

    @Test
    fun testLiveEngineConnectionState() {
        val engine = GeminiLiveEngine(
            apiKey = "test_key",
            liveModel = "gemini-3.8-live"
        )
        assertFalse(engine.isConnected())
    }
}
