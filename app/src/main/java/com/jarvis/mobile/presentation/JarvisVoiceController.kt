package com.jarvis.mobile.presentation

interface JarvisVoiceController {
    fun initialize()
    fun startListening()
    fun stopListening()
    fun speak(text: String)
    fun setVoiceProfile(speed: Float, pitch: Float) {}
    fun setVolume(volume: Float) {}
    fun release()
}