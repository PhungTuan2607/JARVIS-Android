package com.jarvis.mobile.voice.stt

interface SpeechToTextEngine {

    interface Listener {
        fun onReady()
        fun onLevel(level: Float) {}
        fun onPartialResult(text: String)
        fun onEndOfSpeech() {}
        fun onFinalResult(text: String)
        fun onError(message: String)
    }

    fun startListening(listener: Listener)
    fun stopListening()
    fun cancel()
    fun destroy()
}
