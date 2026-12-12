package com.jarvis.mobile.voice.tts

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.jarvis.mobile.voice.audio.AudioFocusManager
import com.jarvis.mobile.voice.audio.BluetoothAudioRouter
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale
import java.util.UUID

class AndroidTextToSpeech(
    context: Context
) : TextToSpeechEngine {

    companion object {
        private const val TAG = "AndroidTextToSpeech"
    }

    private val appContext = context.applicationContext
    private val audioFocusManager = AudioFocusManager(appContext)
    private val bluetoothAudioRouter = BluetoothAudioRouter(appContext)
    private val voiceProfileManager = VoiceProfileManager(appContext)

    private var engine: TextToSpeech? = null
    private var listener: TextToSpeechEngine.Listener? = null
    private var initialized = false
    @Volatile
    private var lastQueuedUtteranceId: String? = null

    override fun initialize(listener: TextToSpeechEngine.Listener) {
        this.listener = listener

        if (engine != null) return

        engine = TextToSpeech(appContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val result = engine?.setLanguage(
                    Locale.forLanguageTag("vi-VN")
                )

                initialized = result != null &&
                        result != TextToSpeech.LANG_MISSING_DATA &&
                        result != TextToSpeech.LANG_NOT_SUPPORTED

                val attributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
                engine?.setAudioAttributes(attributes)

                engine?.setOnUtteranceProgressListener(
                    object : UtteranceProgressListener() {

                        override fun onStart(utteranceId: String?) {
                            this@AndroidTextToSpeech.listener?.onSpeechStarted()
                        }

                        override fun onDone(utteranceId: String?) {
                            if (utteranceId == lastQueuedUtteranceId) {
                                bluetoothAudioRouter.restoreNormalRouting()
                                audioFocusManager.abandonFocus()
                                this@AndroidTextToSpeech.listener?.onSpeechCompleted()
                            }
                        }

                        override fun onStop(utteranceId: String?, interrupted: Boolean) {
                            if (utteranceId == lastQueuedUtteranceId || interrupted) {
                                bluetoothAudioRouter.restoreNormalRouting()
                                audioFocusManager.abandonFocus()
                            }
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            // FIX: Luôn nhả AudioFocus nếu có lỗi, bất kể là câu thứ mấy
                            bluetoothAudioRouter.restoreNormalRouting()
                            audioFocusManager.abandonFocus()
                            this@AndroidTextToSpeech.listener?.onError("TTS playback failed")
                        }

                        override fun onError(utteranceId: String?, errorCode: Int) {
                            // FIX: Tương tự cho hàm onError có errorCode
                            bluetoothAudioRouter.restoreNormalRouting()
                            audioFocusManager.abandonFocus()
                            this@AndroidTextToSpeech.listener?.onError("TTS error: $errorCode")
                        }
                    }
                )

                listener.onInitialized(initialized)

                if (!initialized) {
                    listener.onError(
                        "Thiết bị chưa có dữ liệu giọng nói tiếng Việt"
                    )
                }
            } else {
                initialized = false
                listener.onInitialized(false)
                listener.onError("Không thể khởi tạo Android TTS")
            }
        }
    }

    fun adaptVolumeToNoiseFloor(ambientNoiseRms: Double) {
        val currentHour = ZonedDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh")).hour
        voiceProfileManager.adaptVolumeToNoiseFloor(ambientNoiseRms, currentHour)
    }

    private fun splitIntoSentences(text: String): List<String> {
        if (text.isBlank()) return emptyList()
        val regex = Regex("(?<=[.!?;\n:])\\s+")
        val parts = text.split(regex).map { it.trim() }.filter { it.isNotBlank() }
        return if (parts.isNotEmpty()) parts else listOf(text.trim())
    }

    override fun speak(text: String) {
        val sentences = splitIntoSentences(text)
        if (sentences.isEmpty()) {
            if (!initialized) {
                listener?.onError("TTS chưa sẵn sàng hoặc nội dung trống")
            }
            return
        }
        speakStreaming(sentences)
    }

    override fun speakStreaming(sentences: List<String>) {
        if (!initialized || sentences.isEmpty()) {
            listener?.onError("TTS chưa sẵn sàng hoặc nội dung trống")
            return
        }

        // Request Audio Focus (USAGE_ASSISTANT + AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK) so background media ducks while JARVIS speaks
        audioFocusManager.requestFocus(
            usage = AudioAttributes.USAGE_ASSISTANT,
            focusGain = AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
        )
        bluetoothAudioRouter.routeToBluetoothIfAvailable()

        val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val maxVolumeIndex = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, maxVolumeIndex, 0)

        val ttsParams = Bundle().apply {
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f)
        }

        val queuedUtterances = sentences.map { sentence -> UUID.randomUUID().toString() to sentence }
        lastQueuedUtteranceId = queuedUtterances.last().first

        var anyQueued = false
        queuedUtterances.forEachIndexed { index, (utteranceId, sentence) ->
            val queueMode = if (index == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            val result = engine?.speak(
                sentence,
                queueMode,
                ttsParams,
                utteranceId
            )

            if (result == TextToSpeech.SUCCESS) {
                anyQueued = true
            }
        }

        if (!anyQueued) {
            lastQueuedUtteranceId = null
            bluetoothAudioRouter.restoreNormalRouting()
            audioFocusManager.abandonFocus()
            listener?.onError("Không thể phát giọng nói")
        }
    }

    override fun setSpeechRate(rate: Float) {
        engine?.setSpeechRate(rate)
    }

    override fun setPitch(pitch: Float) {
        engine?.setPitch(pitch)
    }

    override fun stop() {
        lastQueuedUtteranceId = null
        bluetoothAudioRouter.restoreNormalRouting()
        audioFocusManager.abandonFocus()
        engine?.stop()
    }

    override fun shutdown() {
        bluetoothAudioRouter.restoreNormalRouting()
        audioFocusManager.abandonFocus()
        engine?.stop()
        engine?.shutdown()
        engine = null
        listener = null
        initialized = false
    }
}
