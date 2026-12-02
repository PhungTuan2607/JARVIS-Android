package com.jarvis.mobile.voice

import com.jarvis.mobile.voice.model.VoiceStatus
import com.jarvis.mobile.voice.stt.SpeechToTextEngine
import com.jarvis.mobile.voice.tts.TextToSpeechEngine
import org.junit.Assert.assertEquals
import org.junit.Test

class VoiceManagerTest {

    @Test
    fun voiceManagerReceivesFinalResultFromStt() {
        var recognizedResult = ""
        var lastStatus = VoiceStatus.IDLE

        val fakeStt = object : SpeechToTextEngine {
            var listener: SpeechToTextEngine.Listener? = null
            override fun startListening(listener: SpeechToTextEngine.Listener) {
                this.listener = listener
            }
            override fun stopListening() {}
            override fun cancel() {}
            override fun destroy() {}
        }

        val fakeTts = object : TextToSpeechEngine {
            override fun initialize(listener: TextToSpeechEngine.Listener) {
                listener.onInitialized(true)
            }
            override fun speak(text: String) {}
            override fun stop() {}
            override fun shutdown() {}
        }

        val manager = VoiceManager(
            stt = fakeStt,
            tts = fakeTts,
            onStateChanged = { lastStatus = it.status },
            onTextRecognized = { recognizedResult = it }
        )

        manager.initialize()
        manager.startListening()

        // Simulate STT returning corrected text "Laravel"
        fakeStt.listener?.onFinalResult("Laravel")

        assertEquals("Laravel", recognizedResult)
        assertEquals(VoiceStatus.PROCESSING, lastStatus)
    }
}
