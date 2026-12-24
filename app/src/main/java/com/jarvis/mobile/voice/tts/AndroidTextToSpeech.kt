package com.jarvis.mobile.voice.tts

import android.content.Context
import android.media.AudioAttributes
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class AndroidTextToSpeech(
    context: Context
) : TextToSpeechEngine {

    companion object {
        private const val TAG = "AndroidTextToSpeech"

        fun stripMarkdown(text: String): String {
            if (text.isBlank()) return ""
            return text
                .replace(Regex("""```[a-zA-Z]*\n?[\s\S]*?```"""), " ")
                .replace(Regex("""`[^`]+`"""), " ")
                .replace(Regex("""\[([^]]+)\]\([^)]+\)"""), "$1")
                .replace(Regex("""\[\d+]"""), "")
                .replace(Regex("""#+\s*"""), "")
                .replace(Regex("""\*{1,3}"""), "")
                .replace(Regex("""_{1,3}"""), "")
                .replace(Regex("""~{1,2}"""), "")
                .replace(Regex("""^---\s*$""", RegexOption.MULTILINE), "")
                .replace(Regex("""^\s*[-+*]\s+""", RegexOption.MULTILINE), "")
                .replace(Regex("""^\s*\d+\.\s+""", RegexOption.MULTILINE), "")
                .replace(Regex("""\n{3,}"""), "\n\n")
                .trim()
        }
    }

    private val appContext = context.applicationContext
    private val voiceProfileManager = VoiceProfileManager(appContext)

    private var engine: TextToSpeech? = null
    private var listener: TextToSpeechEngine.Listener? = null
    private var initialized = false
    @Volatile
    private var lastQueuedUtteranceId: String? = null
    @Volatile
    private var currentVolume: Float = 1.0f

    private val utteranceMap = ConcurrentHashMap<String, String>()

    override fun setVolume(volume: Float) {
        currentVolume = volume.coerceIn(0.0f, 1.0f)
    }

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
                            if (utteranceId != null) {
                                val sentence = utteranceMap[utteranceId]
                                if (sentence != null) {
                                    this@AndroidTextToSpeech.listener?.onSentenceStarted(sentence)
                                }
                            }
                            this@AndroidTextToSpeech.listener?.onSpeechStarted()
                        }

                        override fun onDone(utteranceId: String?) {
                            if (utteranceId != null) {
                                utteranceMap.remove(utteranceId)
                            }
                            if (utteranceId == lastQueuedUtteranceId && utteranceMap.isEmpty()) {
                                this@AndroidTextToSpeech.listener?.onSpeechCompleted()
                            }
                        }

                        override fun onStop(utteranceId: String?, interrupted: Boolean) {
                            if (utteranceId != null) {
                                utteranceMap.remove(utteranceId)
                            }
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            if (utteranceId != null) {
                                utteranceMap.remove(utteranceId)
                            }
                            this@AndroidTextToSpeech.listener?.onError("TTS playback failed")
                        }

                        override fun onError(utteranceId: String?, errorCode: Int) {
                            if (utteranceId != null) {
                                utteranceMap.remove(utteranceId)
                            }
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
        val adaptedVol = voiceProfileManager.adaptVolumeToNoiseFloor(ambientNoiseRms, currentHour)
        setVolume(adaptedVol)
    }

    private fun splitIntoSentences(text: String): List<String> {
        if (text.isBlank()) return emptyList()
        val regex = Regex("(?<=[.!?;\n:])\\s+")
        val rawParts = text.split(regex).map { it.trim() }.filter { it.isNotBlank() }
        val result = mutableListOf<String>()
        for (part in rawParts) {
            if (part.length > 1000) {
                part.chunked(1000).forEach { result.add(it) }
            } else {
                result.add(part)
            }
        }
        return if (result.isNotEmpty()) result else listOf(text.trim().take(1000))
    }

    override fun speak(text: String) {
        val cleanText = stripMarkdown(text)
        var textToSpeak = cleanText
        if (textToSpeak.length > 3000) {
            val truncated = textToSpeak.take(3000)
            val lastSentenceEnd = truncated.lastIndexOfAny(charArrayOf('.', '!', '?', '\n'))
            val safeText = if (lastSentenceEnd > 1000) truncated.substring(0, lastSentenceEnd + 1) else truncated
            textToSpeak = safeText + " Báo cáo quá dài, tôi đã hiển thị toàn bộ trên màn hình, nhưng chỉ đọc tóm tắt."
        }
        val sentences = splitIntoSentences(textToSpeak)
        if (sentences.isEmpty()) {
            if (!initialized) {
                listener?.onError("TTS chưa sẵn sàng hoặc nội dung trống")
            }
            return
        }
        speakStreaming(sentences)
    }

    override fun speakStreaming(sentences: List<String>, flush: Boolean) {
        if (!initialized || sentences.isEmpty()) {
            listener?.onError("TTS chưa sẵn sàng hoặc nội dung trống")
            return
        }

        if (flush) {
            utteranceMap.clear()
            engine?.stop()
        }

        val ttsParams = Bundle().apply {
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, currentVolume)
        }

        val queuedUtterances = sentences.map { sentence ->
            val id = UUID.randomUUID().toString()
            utteranceMap[id] = sentence
            id to sentence
        }
        lastQueuedUtteranceId = queuedUtterances.last().first

        var anyQueued = false
        queuedUtterances.forEachIndexed { index, (utteranceId, sentence) ->
            val queueMode = if (flush && index == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            val result = engine?.speak(
                sentence,
                queueMode,
                ttsParams,
                utteranceId
            )

            Log.i(TAG, "TTS chunk len=${sentence.length} flush=${flush && index == 0} queued=${utteranceMap.size} utteranceId=$utteranceId result=$result")

            if (result == TextToSpeech.SUCCESS) {
                anyQueued = true
            }
        }

        if (!anyQueued) {
            Log.w(TAG, "TTS speak failed (engine dead or connection lost). Attempting self-healing re-initialization...")
            runCatching {
                engine?.stop()
                engine?.shutdown()
            }
            engine = null
            initialized = false
            utteranceMap.clear()
            lastQueuedUtteranceId = null
            listener?.let { initialize(it) }
            listener?.onError("Lỗi kết nối TTS Engine, đã khôi phục lại bộ phát giọng nói")
        }
    }

    override fun setSpeechRate(rate: Float) {
        engine?.setSpeechRate(rate)
    }

    override fun setPitch(pitch: Float) {
        engine?.setPitch(pitch)
    }

    override fun stop() {
        utteranceMap.clear()
        lastQueuedUtteranceId = null
        engine?.stop()
    }

    override fun shutdown() {
        engine?.stop()
        engine?.shutdown()
        engine = null
        listener = null
        initialized = false
    }
}
