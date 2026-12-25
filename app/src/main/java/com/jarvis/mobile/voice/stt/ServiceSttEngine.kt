package com.jarvis.mobile.voice.stt

import android.content.Context
import android.util.Log
import com.jarvis.mobile.domain.model.SttEngineType
import com.jarvis.mobile.voice.audio.AudioPipeline
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

/**
 * Service STT Engine Implementation for background JarvisService.
 * Handles Whisper Local STT and Android SpeechToText fallback,
 * strips wake word prefix, and reports normalized recognition events.
 */
class ServiceSttEngine(
    private val context: Context,
    private val maxUtteranceDurationMs: Long = 30000L,
    private val sttEngineType: SttEngineType = SttEngineType.AUTO,
    private val speechToTextFallback: SttEngine = AndroidSpeechToText(context)
) : SttEngine {

    companion object {
        private const val TAG = "ServiceSttEngine"
        const val ERROR_MAX_UTTERANCE = -1001
    }

    @Volatile
    private var active = false

    private var sttJob: Job? = null
    private val scope = CoroutineScope(Dispatchers.Main)
    private var sessionStartTimeMs = 0L
    private val sessionCounter = AtomicLong(0L)

    @Volatile
    private var currentSessionId = 0L

    private val whisperStt = WhisperStreamStt(
        context = context,
        fallbackStt = speechToTextFallback,
        sttEngineType = sttEngineType
    )

    override fun startListening(
        audioPipeline: AudioPipeline,
        startTimestampMs: Long,
        listener: SttEngine.Listener
    ) {
        if (active) {
            Log.d(TAG, "STT start ignored: already active sessionId=$currentSessionId")
            return
        }
        active = true
        val sessionId = sessionCounter.incrementAndGet()
        currentSessionId = sessionId
        sessionStartTimeMs = System.currentTimeMillis()

        Log.d(TAG, "Starting STT listening session sessionId=$sessionId type=$sttEngineType from timestamp=$startTimestampMs")

        // Delegate recognition session to WhisperStreamStt (which auto-falls back to AndroidSpeechToText if needed)
        whisperStt.startListening(audioPipeline, startTimestampMs, object : SttEngine.Listener {
            override fun onReady() {
                if (!isCurrent(sessionId)) return
                Log.d(TAG, "STT callback sessionId=$sessionId event=onReady")
                listener.onReady()
            }

            override fun onBeginningOfSpeech() {
                if (!isCurrent(sessionId)) return
                Log.d(TAG, "STT callback sessionId=$sessionId event=onBeginningOfSpeech")
                listener.onBeginningOfSpeech()
            }

            override fun onLevel(level: Float) {
                if (isCurrent(sessionId)) listener.onLevel(level)
            }

            override fun onPartialResult(text: String) {
                if (!isCurrent(sessionId)) return
                Log.d(TAG, "STT callback sessionId=$sessionId event=onPartial chars=${text.length}")
                val cleanPartial = text.replace("(?i)^(hey\\s+)?jarvis[,\\s]*".toRegex(), "").trim()
                val rawPartial = if (cleanPartial.isBlank()) text.trim() else cleanPartial
                listener.onPartialResult(rawPartial)
            }

            override fun onEndOfSpeech() {
                if (!isCurrent(sessionId)) return
                Log.d(TAG, "STT callback sessionId=$sessionId event=onEndOfSpeech")
                listener.onEndOfSpeech()
            }

            override fun onFinalResult(text: String) {
                if (!isCurrent(sessionId)) return
                Log.d(TAG, "STT callback sessionId=$sessionId event=onFinal chars=${text.length}")
                val cleanText = text.replace("(?i)^(hey\\s+)?jarvis[,\\s]*".toRegex(), "").trim()
                val rawText = if (cleanText.isBlank()) text.trim() else cleanText

                Log.d(TAG, "STT final result normalized (chars=${rawText.length})")
                listener.onFinalResult(rawText)
                stopListening()
            }

            override fun onError(message: String) {
                if (!isCurrent(sessionId)) return
                Log.d(TAG, "STT callback sessionId=$sessionId event=onError message=$message")
                Log.e(TAG, "STT error reported: $message")
                listener.onError(message)
                stopListening()
            }

            override fun onError(code: Int, message: String) {
                if (!isCurrent(sessionId)) return
                Log.d(TAG, "STT callback sessionId=$sessionId event=onError code=$code message=$message")
                listener.onError(code, message)
                stopListening()
            }
        })

        // Monitor max utterance duration limit (30s)
        sttJob = scope.launch {
            while (active && currentSessionId == sessionId) {
                delay(500)
                val duration = System.currentTimeMillis() - sessionStartTimeMs
                if (duration >= maxUtteranceDurationMs) {
                    Log.w(TAG, "Reached max utterance duration limit (${maxUtteranceDurationMs}ms). Completing STT. sessionId=$sessionId durationMs=$duration")
                    active = false
                    sttJob = null
                    whisperStt.stopListening()
                    listener.onError(
                        ERROR_MAX_UTTERANCE,
                        "Hết thời gian tối đa nhận dạng (${maxUtteranceDurationMs / 1000}s)"
                    )
                    break
                }
            }
        }
    }

    private fun isCurrent(sessionId: Long): Boolean = active && currentSessionId == sessionId

    override fun stopListening() {
        Log.d(TAG, "STT stopListening sessionId=$currentSessionId wasActive=$active")
        active = false
        sttJob?.cancel()
        sttJob = null
        whisperStt.stopListening()
    }

    override fun destroy() {
        Log.d(TAG, "STT destroy sessionId=$currentSessionId wasActive=$active")
        stopListening()
        whisperStt.destroy()
    }

    override fun isListening(): Boolean = active
}
