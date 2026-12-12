
package com.jarvis.mobile.voice.model

enum class VoiceStatus {
    IDLE,
    INITIALIZING,
    LISTENING,
    PROCESSING,
    SPEAKING,
    ERROR
}

data class VoiceState(
    val status: VoiceStatus = VoiceStatus.IDLE,
    val recognizedText: String = "",
    val partialText: String = "",
    val errorMessage: String? = null
)

