package com.jarvis.mobile.voice.audio

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.log10
import kotlin.math.sqrt

data class SpeechEnergyResult(
    val hasSpeech: Boolean,
    val maxRms: Double,
    val speechFrameCount: Int,
    val noiseFloorRms: Double,
    val voicedRatio: Double = 0.0,
    val avgZcr: Double = 0.0
)

object AudioUtils {

    fun computeRms(shorts: ShortArray): Double {
        if (shorts.isEmpty()) return 0.0
        var sum = 0.0
        for (sample in shorts) {
            val f = sample.toDouble()
            sum += f * f
        }
        return sqrt(sum / shorts.size)
    }

    fun computeRms(pcmBytes: ByteArray): Double {
        if (pcmBytes.isEmpty()) return 0.0
        val shorts = ShortArray(pcmBytes.size / 2)
        ByteBuffer.wrap(pcmBytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(shorts)
        return computeRms(shorts)
    }

    /**
     * Calculates Zero-Crossing Rate (ZCR) of short array.
     * Voiced speech typically has low to moderate ZCR (0.02 to 0.35),
     * while unvoiced / high-frequency noise / wind has very high ZCR (> 0.45).
     */
    fun computeZcr(shorts: ShortArray): Double {
        if (shorts.size < 2) return 0.0
        var crossings = 0
        for (i in 1 until shorts.size) {
            val prev = shorts[i - 1].toInt()
            val curr = shorts[i].toInt()
            if ((prev >= 0 && curr < 0) || (prev < 0 && curr >= 0)) {
                crossings++
            }
        }
        return crossings.toDouble() / (shorts.size - 1)
    }

    fun computeZcr(pcmBytes: ByteArray): Double {
        if (pcmBytes.isEmpty()) return 0.0
        val shorts = ShortArray(pcmBytes.size / 2)
        ByteBuffer.wrap(pcmBytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(shorts)
        return computeZcr(shorts)
    }

    /**
     * Estimates voice bandpass energy ratio (300 Hz to 3400 Hz) vs total energy.
     * Uses a simple difference-based bandpass energy approximation.
     */
    fun computeBandpassEnergyRatio(shorts: ShortArray): Double {
        if (shorts.size < 4) return 0.0
        var totalEnergy = 0.0
        var bandEnergy = 0.0
        for (i in 1 until shorts.size) {
            val s = shorts[i].toDouble()
            val diff = (shorts[i] - shorts[i - 1]).toDouble()
            totalEnergy += s * s
            // Highpass/bandpass approximation: energy in first-difference signal
            bandEnergy += diff * diff
        }
        if (totalEnergy <= 1e-6) return 0.0
        val ratio = bandEnergy / (4.0 * totalEnergy)
        return ratio.coerceIn(0.0, 1.0)
    }

    /**
     * Detects if audio chunk exhibits turbulent wind blowing / heavy breathing noise characteristics:
     * - Extremely high ZCR (> 0.42) with high amplitude (unvoiced wind turbulence)
     * - Extremely low ZCR (< 0.008) with high RMS (low-frequency wind DC pop/rumble)
     */
    fun isWindOrBlowingNoise(shorts: ShortArray): Boolean {
        if (shorts.size < 64) return false
        val rms = computeRms(shorts)
        if (rms < 350.0) return false
        val zcr = computeZcr(shorts)
        return zcr > 0.42 || zcr < 0.008
    }

    fun isWindOrBlowingNoise(chunk: ByteArray): Boolean {
        if (chunk.isEmpty()) return false
        val shorts = ShortArray(chunk.size / 2)
        ByteBuffer.wrap(chunk).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(shorts)
        return isWindOrBlowingNoise(shorts)
    }

    fun isVoicedChunk(
        chunk: ByteArray,
        noiseFloorRms: Double = 50.0,
        minRmsThreshold: Double = 300.0
    ): Boolean {
        val shorts = ShortArray(chunk.size / 2)
        ByteBuffer.wrap(chunk).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(shorts)
        if (shorts.isEmpty()) return false
        if (isWindOrBlowingNoise(shorts)) return false

        val rms = computeRms(shorts)
        val cutoff = maxOf(minRmsThreshold, noiseFloorRms * 1.8)
        if (rms < cutoff) return false

        val zcr = computeZcr(shorts)
        // Voiced speech ZCR range test (avoids extreme high-frequency wind/noise)
        val isZcrVoiced = zcr in 0.015..0.42

        val snrDb = if (noiseFloorRms > 0) 20.0 * log10(maxOf(rms, 1.0) / maxOf(noiseFloorRms, 1.0)) else 10.0
        val isSnrVoiced = snrDb >= 3.5

        return isZcrVoiced && isSnrVoiced
    }

    fun hasSpeechEnergy(
        chunks: List<ByteArray>,
        noiseFloorRms: Double = 50.0,
        minRmsThreshold: Double = 250.0,
        minSpeechFrames: Int = 3
    ): SpeechEnergyResult {
        if (chunks.isEmpty()) {
            return SpeechEnergyResult(false, 0.0, 0, noiseFloorRms)
        }

        val safeNoiseFloor = noiseFloorRms.coerceAtLeast(30.0)
        val cutoff = maxOf(minRmsThreshold, safeNoiseFloor * 1.6)

        var maxRms = 0.0
        var speechFrameCount = 0
        var activeFrameCount = 0
        var totalZcr = 0.0

        for (chunk in chunks) {
            val rms = computeRms(chunk)
            if (rms > maxRms) maxRms = rms

            if (rms >= cutoff) {
                activeFrameCount++
                if (isVoicedChunk(chunk, safeNoiseFloor, minRmsThreshold)) {
                    speechFrameCount++
                    totalZcr += computeZcr(chunk)
                }
            }
        }

        // Evaluate voicedRatio against active frames (above RMS threshold) instead of total pre-roll buffer size
        val voicedRatio = if (activeFrameCount > 0) {
            speechFrameCount.toDouble() / activeFrameCount
        } else {
            0.0
        }
        val avgZcr = if (speechFrameCount > 0) totalZcr / speechFrameCount else 0.0
        val hasSpeech = maxRms >= minRmsThreshold && speechFrameCount >= minSpeechFrames

        return SpeechEnergyResult(
            hasSpeech = hasSpeech,
            maxRms = maxRms,
            speechFrameCount = speechFrameCount,
            noiseFloorRms = safeNoiseFloor,
            voicedRatio = voicedRatio,
            avgZcr = avgZcr
        )
    }
}

