package com.jarvis.mobile.voice.service

/**
 * State Machine Representation for J.A.R.V.I.S Service.
 */
sealed class JarvisState {

    /**
     * Service active, WakeWordDetector holding microphone listening for "Jarvis".
     */
    object Standby : JarvisState()

    /**
     * Wake word detected. Detector released mic, playing activation chime.
     */
    object Handoff : JarvisState()

    /**
     * SpeechRecognizer holding microphone capturing user command.
     */
    data class Listening(val partialText: String = "") : JarvisState()

    /**
     * Processing user command with LocalBrain (Gemini 3.5). No microphone active.
     */
    data class Thinking(val prompt: String = "") : JarvisState()

    /**
     * TextToSpeech Engine speaking response. No microphone active.
     */
    data class Speaking(val text: String) : JarvisState()

    /**
     * Audio capture muted or Service stopped.
     */
    object Muted : JarvisState()

    /**
     * Error state with error details.
     */
    data class Error(val message: String) : JarvisState()

    /**
     * Mất mạng (Offline).
     */
    object Offline : JarvisState()

    /**
     * Đang dùng Local LLM.
     */
    data class LocalOnly(val message: String = "Đang dùng Local LLM") : JarvisState()

    /**
     * Đang chờ người dùng duyệt lệnh.
     */
    data class WaitingApproval(val pendingActionName: String = "", val message: String = "") : JarvisState()
}
