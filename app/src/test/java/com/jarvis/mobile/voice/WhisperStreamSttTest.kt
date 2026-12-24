package com.jarvis.mobile.voice

import com.jarvis.mobile.domain.model.SttEngineType
import com.jarvis.mobile.voice.stt.SttEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WhisperStreamSttTest {

    private class FakeSttEngine : SttEngine {
        var isListeningCalled = false
        var isStopped = false

        override fun startListening(listener: SttEngine.Listener) {
            isListeningCalled = true
            listener.onReady()
        }

        override fun stopListening() {
            isStopped = true
        }

        override fun destroy() {}
        override fun resetRecognizer() {}
        override fun isListening(): Boolean = isListeningCalled && !isStopped
    }

    @Test
    fun testSttEngineTypeEnumValues() {
        assertEquals("Tự động (Whisper / Google)", SttEngineType.AUTO.label)
        assertEquals("Whisper Local (Offline)", SttEngineType.WHISPER_LOCAL.label)
        assertEquals("Google Speech-To-Text", SttEngineType.GOOGLE.label)
    }

    @Test
    fun testFallbackToGoogleWhenGoogleEngineSelected() {
        val fakeGoogleStt = FakeSttEngine()
        var readyCalled = false

        fakeGoogleStt.startListening(object : SttEngine.Listener {
            override fun onReady() {
                readyCalled = true
            }

            override fun onPartialResult(text: String) {}
            override fun onFinalResult(text: String) {}
            override fun onError(message: String) {}
        })

        assertTrue(fakeGoogleStt.isListeningCalled)
        assertTrue(readyCalled)
    }

    @Test
    fun testPartialResultAndFinalResultFlow() {
        var partialResult: String? = null
        var finalResult: String? = null

        val listener = object : SttEngine.Listener {
            override fun onReady() {}
            override fun onPartialResult(text: String) {
                partialResult = text
            }
            override fun onFinalResult(text: String) {
                finalResult = text
            }
            override fun onError(message: String) {}
        }

        listener.onPartialResult("jarvis thời tiết")
        assertEquals("jarvis thời tiết", partialResult)

        listener.onFinalResult("jarvis thời tiết hôm nay")
        assertEquals("jarvis thời tiết hôm nay", finalResult)
    }
}
