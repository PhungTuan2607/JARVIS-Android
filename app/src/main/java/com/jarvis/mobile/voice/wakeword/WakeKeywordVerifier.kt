package com.jarvis.mobile.voice.wakeword

import android.content.Context
import android.util.Log
import com.jarvis.mobile.voice.stt.LocalWhisperEngine
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.Normalizer
import java.util.Locale

data class KeywordVerificationResult(
    val accepted: Boolean,
    val transcript: String,
    val reason: String,
    val modelActive: Boolean
)

/**
 * Stage 2 Wake Word Keyword Verifier.
 *
 * When a real offline Whisper model (e.g. Whisper `small`) is installed and ready in
 * [LocalWhisperEngine], this verifier transcribes the 1.5s pre-roll PCM window and confirms
 * the spoken text actually contains "hey jarvis" or "jarvis" (strict word-boundary match
 * plus close Vietnamese/English STT spellings) before Stage 3 speaker verification runs.
 *
 * When no runnable offline Whisper model is present yet, it passes through transparently so
 * Stage 1 (VAD + OWW) and Stage 3 (CAM++ + ECAPA-TDNN + ReplaySpoof) continue protecting the app.
 */
class WakeKeywordVerifier(
    context: Context,
    private val whisperEngine: LocalWhisperEngine? = null,
    private val ownsEngine: Boolean = false
) : AutoCloseable {

    companion object {
        private const val TAG = "WakeKeywordVerifier"

        // Normalized lowercase ASCII/token patterns that represent genuine "hey jarvis" / "jarvis"
        // utterances when decoded by multilingual Whisper `small` (English + Vietnamese accents).
        private val EXACT_PHRASES = listOf(
            "hey jarvis",
            "ok jarvis",
            "okay jarvis",
            "jarvis",
            "hey javis",
            "javis",
            "ja vis",
            "jar vis",
            "jovis",
            "gia vit",
            "gia vis",
            "da vit",
            "da vis",
            "cha vit",
            "tra vit",
            "charvis",
            "garvis",
            "yarvis"
        )

        fun normalizeTranscript(raw: String): String {
            val lower = raw.lowercase(Locale.US)
            val decomposed = Normalizer.normalize(lower, Normalizer.Form.NFD)
                .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
                .replace('đ', 'd')
            return decomposed
                .replace(Regex("[^a-z0-9\\s]"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
        }

        fun containsWakeWord(transcript: String): Boolean {
            val norm = normalizeTranscript(transcript)
            if (norm.isBlank()) return false
            val padded = " $norm "
            return EXACT_PHRASES.any { phrase ->
                padded.contains(" $phrase ")
            }
        }
    }

    @Volatile
    private var loggedInactiveOnce = false

    val isModelActive: Boolean
        get() = whisperEngine?.isReady == true

    fun verify(preRollChunks: List<ByteArray>): KeywordVerificationResult {
        val engine = whisperEngine
        if (engine == null || !engine.isReady) {
            if (!loggedInactiveOnce) {
                loggedInactiveOnce = true
                Log.w(
                    TAG,
                    "Stage 2 Whisper small model is disabled/lazy (saving ~884MB RAM); passing through to Stage 3 speaker ensemble."
                )
            }
            return KeywordVerificationResult(
                accepted = true,
                transcript = "",
                reason = "MODEL_NOT_INSTALLED_PASSTHROUGH",
                modelActive = false
            )
        }

        val pcm = pcmChunksToShorts(preRollChunks)
        if (pcm.isEmpty()) {
            return KeywordVerificationResult(
                accepted = false,
                transcript = "",
                reason = "EMPTY_AUDIO",
                modelActive = true
            )
        }

        val transcript = runCatching { engine.transcribe(pcm) }.getOrElse { e ->
            Log.e(TAG, "Whisper keyword verification failed: ${e.message}", e)
            return KeywordVerificationResult(
                accepted = false,
                transcript = "",
                reason = "TRANSCRIBE_ERROR",
                modelActive = true
            )
        }

        val matched = containsWakeWord(transcript)
        Log.i(
            TAG,
            "STAGE2_VERIFY model=${engine.modelName} accepted=$matched transcript='$transcript'"
        )
        return KeywordVerificationResult(
            accepted = matched,
            transcript = transcript,
            reason = if (matched) "KEYWORD_CONFIRMED" else "KEYWORD_MISMATCH",
            modelActive = true
        )
    }

    private fun pcmChunksToShorts(chunks: List<ByteArray>): ShortArray {
        val totalBytes = chunks.sumOf { it.size }
        if (totalBytes < 2) return ShortArray(0)
        val out = ShortArray(totalBytes / 2)
        var offset = 0
        for (chunk in chunks) {
            val usable = chunk.size - (chunk.size % 2)
            if (usable <= 0) continue
            val shortCount = usable / 2
            ByteBuffer.wrap(chunk, 0, usable).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                .get(out, offset, shortCount)
            offset += shortCount
        }
        return if (offset == out.size) out else out.copyOf(offset)
    }

    override fun close() {
        if (ownsEngine) {
            runCatching { whisperEngine?.close() }
        }
    }
}
