
package com.jarvis.mobile.voice.tts

interface TextToSpeechEngine {

    interface Listener {
        fun onInitialized(success: Boolean)
        fun onSpeechStarted()
        fun onSentenceStarted(sentence: String) {}
        fun onSpeechCompleted()
        fun onError(message: String)
    }

    fun initialize(listener: Listener)
    fun speak(text: String)
    fun speakStreaming(sentences: List<String>, flush: Boolean = true) {
        speak(sentences.joinToString(" "))
    }
    fun setSpeechRate(rate: Float) {}
    fun setPitch(pitch: Float) {}
    fun setVolume(volume: Float) {}
    fun stop()
    fun shutdown()
}
