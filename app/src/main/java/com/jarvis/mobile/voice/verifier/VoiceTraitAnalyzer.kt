package com.jarvis.mobile.voice.verifier

import com.jarvis.mobile.voice.audio.AudioUtils
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.sqrt

enum class EstimatedGender {
    MALE,
    FEMALE,
    UNKNOWN
}

enum class SpeechEnergyLevel {
    QUIET,
    NORMAL,
    LOUD
}

data class VoiceTraitEstimate(
    val estimatedPitchHz: Double,
    val gender: EstimatedGender,
    val confidence: Float,
    val energyRms: Double,
    val energyLevel: SpeechEnergyLevel,
    val voicedFrameCount: Int
)

/**
 * Lightweight on-device voice trait analyzer (no cloud audio upload).
 * Estimates fundamental frequency (F0) via normalized autocorrelation,
 * soft gender hint (MALE / FEMALE / UNKNOWN with confidence), and speech energy level.
 */
object VoiceTraitAnalyzer {
    private const val DEFAULT_SAMPLE_RATE = 16_000
    private const val FRAME_SIZE = 512      // 32ms @ 16kHz
    private const val FRAME_HOP = 256       // 16ms hop
    private const val MIN_PITCH_HZ = 75.0
    private const val MAX_PITCH_HZ = 350.0
    private const val MIN_VOICED_RMS = 350.0
    private const val MIN_PERIODICITY = 0.45

    private const val MALE_UPPER_HZ = 155.0
    private const val FEMALE_LOWER_HZ = 185.0
    private const val MIN_VOICED_FRAMES = 3

    fun analyze(pcmBytes: ByteArray, sampleRateHz: Int = DEFAULT_SAMPLE_RATE): VoiceTraitEstimate {
        if (pcmBytes.size < 2) {
            return VoiceTraitEstimate(0.0, EstimatedGender.UNKNOWN, 0f, 0.0, SpeechEnergyLevel.QUIET, 0)
        }
        val shorts = ShortArray(pcmBytes.size / 2)
        ByteBuffer.wrap(pcmBytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(shorts)
        return analyze(shorts, sampleRateHz)
    }

    fun analyze(samples: ShortArray, sampleRateHz: Int = DEFAULT_SAMPLE_RATE): VoiceTraitEstimate {
        if (samples.isEmpty() || sampleRateHz <= 0) {
            return VoiceTraitEstimate(0.0, EstimatedGender.UNKNOWN, 0f, 0.0, SpeechEnergyLevel.QUIET, 0)
        }

        val overallRms = AudioUtils.computeRms(samples)
        val energyLevel = classifyEnergy(overallRms)

        val minLag = (sampleRateHz / MAX_PITCH_HZ).toInt().coerceAtLeast(1)
        val maxLag = (sampleRateHz / MIN_PITCH_HZ).toInt().coerceAtMost(FRAME_SIZE / 2)

        val pitches = mutableListOf<Double>()
        var start = 0
        while (start + FRAME_SIZE <= samples.size) {
            val frame = ShortArray(FRAME_SIZE) { samples[start + it] }
            val frameRms = AudioUtils.computeRms(frame)
            if (frameRms >= MIN_VOICED_RMS) {
                val (bestLag, periodicity) = estimateLagAutocorrelation(frame, minLag, maxLag)
                if (bestLag > 0 && periodicity >= MIN_PERIODICITY) {
                    val f0 = sampleRateHz.toDouble() / bestLag
                    if (f0 in MIN_PITCH_HZ..MAX_PITCH_HZ) {
                        pitches.add(f0)
                    }
                }
            }
            start += FRAME_HOP
        }

        if (pitches.size < MIN_VOICED_FRAMES) {
            return VoiceTraitEstimate(
                estimatedPitchHz = if (pitches.isEmpty()) 0.0 else median(pitches),
                gender = EstimatedGender.UNKNOWN,
                confidence = 0f,
                energyRms = overallRms,
                energyLevel = energyLevel,
                voicedFrameCount = pitches.size
            )
        }

        val medianPitch = median(pitches)
        val (gender, confidence) = classifyGenderFromPitch(medianPitch, pitches.size)

        return VoiceTraitEstimate(
            estimatedPitchHz = medianPitch,
            gender = gender,
            confidence = confidence,
            energyRms = overallRms,
            energyLevel = energyLevel,
            voicedFrameCount = pitches.size
        )
    }

    internal fun classifyEnergy(rms: Double): SpeechEnergyLevel = when {
        rms < 900.0 -> SpeechEnergyLevel.QUIET
        rms > 4200.0 -> SpeechEnergyLevel.LOUD
        else -> SpeechEnergyLevel.NORMAL
    }

    internal fun classifyGenderFromPitch(pitchHz: Double, voicedFrames: Int): Pair<EstimatedGender, Float> {
        val frameFactor = (voicedFrames / 12.0f).coerceIn(0.4f, 1.0f)
        return when {
            pitchHz <= 0.0 -> EstimatedGender.UNKNOWN to 0f
            pitchHz < MALE_UPPER_HZ -> {
                val distance = ((MALE_UPPER_HZ - pitchHz) / 55.0).coerceIn(0.15, 1.0).toFloat()
                EstimatedGender.MALE to (distance * frameFactor).coerceIn(0.2f, 0.95f)
            }
            pitchHz > FEMALE_LOWER_HZ -> {
                val distance = ((pitchHz - FEMALE_LOWER_HZ) / 65.0).coerceIn(0.15, 1.0).toFloat()
                EstimatedGender.FEMALE to (distance * frameFactor).coerceIn(0.2f, 0.95f)
            }
            else -> {
                // Ambiguous overlap band (155..185 Hz)
                EstimatedGender.UNKNOWN to (0.25f * frameFactor).coerceIn(0.1f, 0.35f)
            }
        }
    }

    private fun estimateLagAutocorrelation(
        frame: ShortArray,
        minLag: Int,
        maxLag: Int
    ): Pair<Int, Double> {
        val n = frame.size
        var mean = 0.0
        for (s in frame) mean += s
        mean /= n
        val centered = DoubleArray(n) { frame[it] - mean }

        var bestLag = -1
        var bestCorr = 0.0
        for (lag in minLag..maxLag) {
            var dot = 0.0
            var energyA = 0.0
            var energyB = 0.0
            val count = n - lag
            if (count < 64) continue
            for (i in 0 until count) {
                val a = centered[i]
                val b = centered[i + lag]
                dot += a * b
                energyA += a * a
                energyB += b * b
            }
            val denom = sqrt(energyA * energyB)
            if (denom <= 1e-6) continue
            val corr = dot / denom
            if (corr > bestCorr) {
                bestCorr = corr
                bestLag = lag
            }
        }
        return bestLag to bestCorr
    }

    private fun median(values: List<Double>): Double {
        if (values.isEmpty()) return 0.0
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 0) {
            (sorted[mid - 1] + sorted[mid]) / 2.0
        } else {
            sorted[mid]
        }
    }

    @Suppress("unused")
    private fun safeAbs(v: Double): Double = abs(v)
}
