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
    val avgZcr: Double = 0.0,
    // Observability only: no current gate reads these two fields.
    val activeFrameCount: Int = 0,
    val speechDurationMs: Long = 0L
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
     * Peak normalized autocorrelation in the 100..400 Hz pitch range (16 kHz PCM).
     * Voiced speech is periodic; broadband wind is not. This is a conservative acoustic feature,
     * not a hard classifier: callers combine it with RMS/ZCR and require multiple frames.
     */
    fun computeVoicingPeriodicity(shorts: ShortArray): Double {
        val n = shorts.size
        if (n < 160) return 0.0
        var mean = 0.0
        for (s in shorts) mean += s
        mean /= n
        val centered = DoubleArray(n) { shorts[it] - mean }
        val minLag = 40
        val maxLag = minOf(160, n - 80)
        if (maxLag < minLag) return 0.0
        var best = 0.0
        for (lag in minLag..maxLag) {
            var dot = 0.0
            var energyA = 0.0
            var energyB = 0.0
            val count = n - lag
            for (i in 0 until count) {
                val a = centered[i]
                val b = centered[i + lag]
                dot += a * b
                energyA += a * a
                energyB += b * b
            }
            if (energyA > 1e-6 && energyB > 1e-6) {
                val corr = dot / sqrt(energyA * energyB)
                if (corr > best) best = corr
            }
        }
        return best.coerceIn(0.0, 1.0)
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

    /**
     * Additional high-RMS aperiodic check for wind/heavy breathing. It intentionally only
     * flags frames that are both high energy and lack pitch periodicity; callers should require
     * persistence across consecutive frames before suppressing wake.
     */
    fun isLikelyWindNoise(shorts: ShortArray): Boolean {
        if (shorts.size < 64) return false
        val rms = computeRms(shorts)
        if (rms < 350.0) return false
        val zcr = computeZcr(shorts)
        if (zcr > 0.42 || zcr < 0.008) return true
        if (zcr < 0.06) return false
        return computeVoicingPeriodicity(shorts) < 0.22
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
        if (computeVoicingPeriodicity(shorts) < 0.20) return false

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
        minSpeechFrames: Int = 3,
        minSpeechDurationMs: Long = 0L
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
        var speechBytes = 0L

        for (chunk in chunks) {
            val rms = computeRms(chunk)
            if (rms > maxRms) maxRms = rms

            if (rms >= cutoff) {
                activeFrameCount++
                if (isVoicedChunk(chunk, safeNoiseFloor, minRmsThreshold)) {
                    speechFrameCount++
                    speechBytes += chunk.size
                    totalZcr += computeZcr(chunk)
                }
            }
        }

        // Evaluate voicedRatio over ALL chunks in the window, not only frames already above
        // the RMS cutoff. Otherwise a few loud noise frames can make 3/3 look like 100% voiced.
        val voicedRatio = if (chunks.isNotEmpty()) {
            speechFrameCount.toDouble() / chunks.size
        } else {
            0.0
        }
        val avgZcr = if (speechFrameCount > 0) totalZcr / speechFrameCount else 0.0
        val speechDurationMs = (speechBytes * 1000L) / 32000L
        val hasSpeech = maxRms >= minRmsThreshold &&
            speechFrameCount >= minSpeechFrames &&
            speechDurationMs >= minSpeechDurationMs

        return SpeechEnergyResult(
            hasSpeech = hasSpeech,
            maxRms = maxRms,
            speechFrameCount = speechFrameCount,
            noiseFloorRms = safeNoiseFloor,
            voicedRatio = voicedRatio,
            avgZcr = avgZcr,
            activeFrameCount = activeFrameCount,
            speechDurationMs = speechDurationMs
        )
    }

    /** Segment-level wind test: sustained aperiodic/high-ZCR active frames, not one stray frame. */
    fun isWindDominated(chunks: List<ByteArray>, noiseFloorRms: Double = 50.0): Boolean {
        if (chunks.isEmpty()) return false
        val cutoff = maxOf(300.0, noiseFloorRms * 1.5)
        var activeFrames = 0
        var windLikeFrames = 0
        var extremeWindFrames = 0
        for (chunk in chunks) {
            val shorts = ShortArray(chunk.size / 2)
            ByteBuffer.wrap(chunk).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(shorts)
            val rms = computeRms(shorts)
            if (rms < cutoff) continue
            activeFrames++
            val zcr = computeZcr(shorts)
            val extreme = rms >= 350.0 && (zcr > 0.42 || zcr < 0.008)
            val aperiodic = rms >= 350.0 && zcr >= 0.06 &&
                computeVoicingPeriodicity(shorts) < 0.22
            if (extreme) extremeWindFrames++
            if (extreme || aperiodic) windLikeFrames++
        }
        if (activeFrames == 0) return false
        if (activeFrames < 5) return extremeWindFrames > 0
        return windLikeFrames.toDouble() / activeFrames >= 0.40
    }
}
