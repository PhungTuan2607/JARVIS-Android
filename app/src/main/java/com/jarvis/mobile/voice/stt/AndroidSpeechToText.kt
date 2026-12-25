package com.jarvis.mobile.voice.stt

import android.content.Context
import android.content.Intent
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import com.jarvis.mobile.data.local.JarvisDatabase
import com.jarvis.mobile.voice.audio.AudioPipeline
import com.jarvis.mobile.voice.audio.AudioRouteManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class AndroidSpeechToText(
    context: Context,
    private val audioRouteManager: AudioRouteManager = AudioRouteManager.getInstance(context.applicationContext)
) : SttEngine {

    companion object {
        private const val TAG = "STT"
    }

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(Dispatchers.Main)
    private val mainHandler = Handler(Looper.getMainLooper())

    private var recognizer: SpeechRecognizer? = null
    private var listener: SttEngine.Listener? = null
    private var sessionGeneration = 0L
    private var acceptingCallbacks = false
    private var recognitionActive = false

    override fun startListening(
        audioPipeline: AudioPipeline,
        startTimestampMs: Long,
        listener: SttEngine.Listener
    ) {
        Log.i(TAG, "AndroidSpeechToText startListening(audioPipeline) called -> delegating to Android SpeechRecognizer")
        startListening(listener)
    }

    override fun startListening(listener: SttEngine.Listener) {
        this.listener = listener
        sessionGeneration++
        acceptingCallbacks = false
        recognitionActive = false

        if (!SpeechRecognizer.isRecognitionAvailable(appContext)) {
            Log.e(TAG, "STT start error: Device does not support SpeechRecognizer")
            listener.onError("Thiết bị không hỗ trợ nhận diện giọng nói")
            return
        }

        try {

            if (recognizer == null) {
                recognizer = SpeechRecognizer.createSpeechRecognizer(appContext)
                recognizer?.setRecognitionListener(recognitionListener)
            }

            val audioSource = audioRouteManager.getAudioSourceForRecording()
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "vi-VN")
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "vi-VN")
                putExtra(RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE, "vi-VN")
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, appContext.packageName)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 5000L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2500L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 2500L)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, audioSource)
                }
            }

            Log.i(
                TAG,
                "STT audioSource=${if (audioSource == MediaRecorder.AudioSource.VOICE_COMMUNICATION) "VOICE_COMMUNICATION" else "VOICE_RECOGNITION"}"
            )
            recognizer?.startListening(intent)
            recognitionActive = true

        } catch (e: SecurityException) {
            Log.e(TAG, "STT start SecurityException: ${e.message}")
            listener.onError("Chưa được cấp quyền microphone")
        } catch (e: Exception) {
            Log.e(TAG, "STT start Exception: ${e.message}")
            listener.onError(e.message ?: "Không thể khởi động STT")
        }
    }

    override fun stopListening() {
        if (recognitionActive) {
            Log.i(TAG, "STT stopListening requested")
            recognizer?.stopListening()
            recognitionActive = false
        } else {
            Log.d(TAG, "STT stopListening ignored: recognition already terminal")
        }
    }

    override fun cancel() {
        Log.i(TAG, "STT cancel requested")
        acceptingCallbacks = false
        sessionGeneration++
        recognitionActive = false
        recognizer?.cancel()
    }

    override fun destroy() {
        Log.i(TAG, "STT destroy requested")
        acceptingCallbacks = false
        sessionGeneration++
        recognitionActive = false
        recognizer?.destroy()
        recognizer = null
        listener = null
    }

    override fun resetRecognizer() {
        Log.i(TAG, "STT resetRecognizer requested")
        acceptingCallbacks = false
        sessionGeneration++
        recognitionActive = false
        listener = null
        val resetBlock = Runnable {
            try {
                recognizer?.destroy()
            } catch (e: Exception) {
                Log.w(TAG, "Error destroying recognizer during reset: ${e.message}")
            } finally {
                recognizer = null
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            resetBlock.run()
        } else {
            mainHandler.post(resetBlock)
        }
    }

    private val recognitionListener = object : RecognitionListener {

        override fun onReadyForSpeech(params: Bundle?) {
            acceptingCallbacks = true
            Log.i(TAG, "STT onReadyForSpeech")
            listener?.onReady()
        }

        override fun onBeginningOfSpeech() {
            if (!acceptingCallbacks) return
            Log.i(TAG, "STT onBeginningOfSpeech")
            listener?.onBeginningOfSpeech()
        }

        override fun onRmsChanged(rmsdB: Float) {
            if (!acceptingCallbacks) return
            val level = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
            listener?.onLevel(level)
        }

        override fun onBufferReceived(buffer: ByteArray?) = Unit

        override fun onEndOfSpeech() {
            if (!acceptingCallbacks) return
            Log.i(TAG, "STT onEndOfSpeech")
            listener?.onEndOfSpeech()
        }

        override fun onError(error: Int) {
            acceptingCallbacks = false
            recognitionActive = false
            val errorMsg = when (error) {
                SpeechRecognizer.ERROR_AUDIO -> "Lỗi âm thanh (code 3)"
                SpeechRecognizer.ERROR_CLIENT -> "Lỗi client STT (code 5)"
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Chưa đủ quyền micro (code 9)"
                SpeechRecognizer.ERROR_NETWORK -> "Lỗi mạng (code 2)"
                SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Lỗi hết giờ kết nối mạng (code 1)"
                SpeechRecognizer.ERROR_NO_MATCH -> "Không nghe thấy câu lệnh (code 7)"
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Bộ STT đang bận (code 8)"
                SpeechRecognizer.ERROR_SERVER -> "Lỗi máy chủ STT (code 4)"
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Hết thời gian cất lời (code 6)"
                else -> "Lỗi STT không xác định (code $error)"
            }
            Log.e(TAG, "STT error: code=$error message=$errorMsg")
            listener?.onError(error, errorMsg)
        }

        override fun onResults(results: Bundle?) {
            acceptingCallbacks = false
            recognitionActive = false
            val text = results
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()
                .orEmpty()

            Log.i(TAG, "STT final result received (chars=${text.length})")
            val target = listener
            val generation = sessionGeneration

            if (text.isNotBlank()) {
                scope.launch(Dispatchers.IO) {
                    val corrector = CustomVocabularyCorrector(JarvisDatabase.getInstance(appContext))
                    val corrected = corrector.correct(text)
                    withContext(Dispatchers.Main) {
                        if (generation == sessionGeneration) {
                            target?.onFinalResult(corrected)
                        } else {
                            Log.w(TAG, "STT dropped stale final result from generation=$generation")
                        }
                    }
                }
            } else {
                if (generation == sessionGeneration) {
                    target?.onError(
                        SpeechRecognizer.ERROR_NO_MATCH,
                        "Không nhận diện được nội dung câu lệnh"
                    )
                }
            }
        }

        override fun onPartialResults(partialResults: Bundle?) {
            if (!acceptingCallbacks) return
            val text = partialResults
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()
                .orEmpty()

            if (text.isNotBlank()) {
                Log.d(TAG, "STT partial result received (chars=${text.length})")
                listener?.onPartialResult(text)
            }
        }

        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }
}
