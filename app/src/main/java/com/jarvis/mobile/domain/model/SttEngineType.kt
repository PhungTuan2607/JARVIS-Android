package com.jarvis.mobile.domain.model

/**
 * Engine type for Speech-To-Text (STT) recognition.
 */
enum class SttEngineType(
    val label: String,
    val description: String
) {
    AUTO(
        label = "Tự động (Whisper / Google)",
        description = "Ưu tiên Whisper Local offline nếu có model, tự chuyển Google STT khi thiếu"
    ),
    WHISPER_LOCAL(
        label = "Whisper Local (Offline)",
        description = "Nhận dạng giọng nói cục bộ trên thiết bị, hoạt động khi không có mạng"
    ),
    GOOGLE(
        label = "Google Speech-To-Text",
        description = "Nhận dạng giọng nói qua Google Cloud / System SpeechRecognizer"
    )
}
