package com.jarvis.mobile.voice.verifier

import com.jarvis.mobile.voice.audio.AudioUtils
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max

/**
 * Evaluates voice enrollment audio quality using dBFS, noise floor, SNR, clipping,
 * and optional ASR transcript verification.
 */
object EnrollmentQualityEvaluator {

    enum class NoiseEnvironment {
        QUIET,     // < -45 dBFS
        MODERATE,  // -45 .. -35 dBFS
        NOISY      // > -35 dBFS
    }

    data class EnrollmentAudioQuality(
        val totalBytes: Int,
        val durationMs: Long,
        val avgDbfs: Double,
        val peakDbfs: Double,
        val noiseFloorDbfs: Double,
        val snrDb: Double,
        val speechDurationMs: Long,
        val voicedRatio: Double,
        val isClipping: Boolean,
        val accepted: Boolean,
        val issue: String?
    )

    enum class MatchStatus {
        EXACT,
        ALIAS_CONFIRMED,
        UNCLEAR,
        NO_SPEECH
    }

    data class TranscriptCheckResult(
        val expectedNormalized: String,
        val recognizedNormalized: String,
        val matchRatio: Double,
        val isMatch: Boolean,
        val status: MatchStatus = if (isMatch) MatchStatus.EXACT else MatchStatus.UNCLEAR,
        val matchedAlias: String? = null
    )

    private const val MIN_ENROLLMENT_BYTES = 38400   // 1.2 s @ 16kHz 16-bit mono
    private const val CLIPPING_PEAK_THRESHOLD = 31000
    private const val MIN_SPEECH_RMS = 250.0
    private const val MIN_PEAK_RMS = 300.0
    private const val MIN_SNR_DB = 8.0
    private const val DEFAULT_TRANSCRIPT_MATCH_THRESHOLD = 0.60

    fun computeDbfs(rms: Double): Double {
        if (rms <= 1e-6) return -96.0
        return (20.0 * log10(rms / 32768.0)).coerceIn(-96.0, 0.0)
    }

    fun evaluateNoiseEnvironment(noiseFloorRms: Double): NoiseEnvironment {
        val db = computeDbfs(noiseFloorRms)
        return when {
            db < -45.0 -> NoiseEnvironment.QUIET
            db <= -35.0 -> NoiseEnvironment.MODERATE
            else -> NoiseEnvironment.NOISY
        }
    }

    fun evaluatePhraseAudio(
        chunks: List<ByteArray>,
        noiseFloorRms: Double = 50.0
    ): EnrollmentAudioQuality {
        val totalBytes = chunks.sumOf { it.size }
        val durationMs = (totalBytes * 1000L) / 32000L
        val safeNoiseFloor = noiseFloorRms.coerceAtLeast(30.0)
        val noiseFloorDbfs = computeDbfs(safeNoiseFloor)

        if (chunks.isEmpty() || totalBytes < MIN_ENROLLMENT_BYTES) {
            return EnrollmentAudioQuality(
                totalBytes = totalBytes,
                durationMs = durationMs,
                avgDbfs = -96.0,
                peakDbfs = -96.0,
                noiseFloorDbfs = noiseFloorDbfs,
                snrDb = 0.0,
                speechDurationMs = 0L,
                voicedRatio = 0.0,
                isClipping = false,
                accepted = false,
                issue = "too_short"
            )
        }

        var peakAbs = 0
        var rmsSum = 0.0
        var rmsCount = 0
        for (chunk in chunks) {
            val shorts = ShortArray(chunk.size / 2)
            ByteBuffer.wrap(chunk).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(shorts)
            for (s in shorts) {
                val a = abs(s.toInt())
                if (a > peakAbs) peakAbs = a
            }
            rmsSum += AudioUtils.computeRms(shorts)
            rmsCount++
        }

        val avgRms = if (rmsCount > 0) rmsSum / rmsCount else 0.0
        val speechCheck = AudioUtils.hasSpeechEnergy(
            chunks = chunks,
            noiseFloorRms = safeNoiseFloor,
            minRmsThreshold = MIN_SPEECH_RMS,
            minSpeechFrames = 3,
            minSpeechDurationMs = 160L
        )
        val snrDb = 20.0 * log10(max(speechCheck.maxRms, 1.0) / safeNoiseFloor)
        val isClipping = peakAbs >= CLIPPING_PEAK_THRESHOLD
        val avgDbfs = computeDbfs(avgRms)
        val peakDbfs = computeDbfs(peakAbs.toDouble())

        val issue = when {
            isClipping -> "clipping"
            !speechCheck.hasSpeech || speechCheck.maxRms < MIN_PEAK_RMS -> "too_quiet"
            snrDb < MIN_SNR_DB -> "low_snr"
            else -> null
        }

        return EnrollmentAudioQuality(
            totalBytes = totalBytes,
            durationMs = durationMs,
            avgDbfs = avgDbfs,
            peakDbfs = peakDbfs,
            noiseFloorDbfs = noiseFloorDbfs,
            snrDb = snrDb,
            speechDurationMs = speechCheck.speechDurationMs,
            voicedRatio = speechCheck.voicedRatio,
            isClipping = isClipping,
            accepted = issue == null,
            issue = issue
        )
    }

    private val JARVIS_PHONETIC_ALIASES = listOf(
        "hãy cho biết", "cho biết",
        "gia vít", "gia vit", "da vít", "da vit",
        "ra vít", "ra vit", "xa vít", "xa vit",
        "ja vis", "javis", "jar vis", "ja vits",
        "travis", "charvis", "chavis", "jabis", "javi"
    )

    fun findJarvisAlias(text: String): String? {
        val lower = text.lowercase(Locale.ROOT)
            .replace(Regex("""[^\p{L}\p{N}\s]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
        return JARVIS_PHONETIC_ALIASES.firstOrNull { lower.contains(it) }
    }

    fun normalizeForMatch(text: String): String {
        var clean = text.lowercase(Locale.ROOT)
            .replace(Regex("""[^\p{L}\p{N}\s]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
        for (v in JARVIS_PHONETIC_ALIASES) {
            clean = clean.replace(v, "jarvis")
        }
        return clean
    }

    fun computeRealWorldThreshold(testWakeScore: Float, backendName: String): Float {
        return if (backendName == "CAMPP") {
            (testWakeScore - 0.08f).coerceIn(0.28f, 0.72f)
        } else {
            (testWakeScore - 0.08f).coerceIn(0.55f, 0.88f)
        }
    }

    fun evaluateTranscriptMatch(
        expectedPhrase: String,
        recognizedText: String,
        threshold: Double = DEFAULT_TRANSCRIPT_MATCH_THRESHOLD
    ): TranscriptCheckResult {
        val rawLower = recognizedText.lowercase(Locale.ROOT)
        val aliasUsed = findJarvisAlias(rawLower)
        val normExpected = normalizeForMatch(expectedPhrase)
        val normRecognized = normalizeForMatch(recognizedText)
        if (normExpected.isBlank()) {
            return TranscriptCheckResult(normExpected, normRecognized, 1.0, true, MatchStatus.EXACT, null)
        }
        if (normRecognized.isBlank()) {
            return TranscriptCheckResult(normExpected, normRecognized, 0.0, false, MatchStatus.NO_SPEECH, null)
        }
        val expectedTokens = normExpected.split(" ").filter { it.isNotBlank() }
        val recognizedTokens = normRecognized.split(" ").filter { it.isNotBlank() }.toSet()
        val matched = expectedTokens.count { it in recognizedTokens }
        val ratio = if (expectedTokens.isNotEmpty()) matched.toDouble() / expectedTokens.size else 0.0
        val isMatch = ratio >= threshold
        val status = when {
            isMatch && aliasUsed != null && !rawLower.contains("jarvis") -> MatchStatus.ALIAS_CONFIRMED
            isMatch -> MatchStatus.EXACT
            else -> MatchStatus.UNCLEAR
        }
        return TranscriptCheckResult(
            expectedNormalized = normExpected,
            recognizedNormalized = normRecognized,
            matchRatio = ratio,
            isMatch = isMatch,
            status = status,
            matchedAlias = aliasUsed
        )
    }
}
