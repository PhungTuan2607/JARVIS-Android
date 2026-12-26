package com.jarvis.mobile.voice.verifier

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Lightweight acoustic replay / speaker-playback check (Stage 3 anti-spoof heuristic).
 *
 * Phone/laptop speakers typically exhibit:
 * - Severe low-frequency roll-off below ~250 Hz compared to near-field human voice.
 * - Compressed/flat energy distribution in the upper mid-band (1-3.5 kHz) with reduced dynamic range.
 *
 * This does NOT replace a neural anti-spoofing model (e.g. AASIST), but provides a fast,
 * zero-dependency gate that rejects obvious speaker playback before granting an owner session.
 */
object ReplaySpoofDetector {

    data class Result(
        val isLikelyReplay: Boolean,
        val lowBandRatio: Double,
        val highMidRatio: Double,
        val dynamicRangeDb: Double,
        val reason: String
    )

    private const val SAMPLE_RATE = 16000
    private const val FRAME_LEN = 320 // 20 ms
    private const val FFT_N = 256
    private const val BINS = FFT_N / 2 + 1

    private val DFT_COS = Array(BINS) { k ->
        DoubleArray(FFT_N) { n -> cos(2.0 * PI * k * n / FFT_N) }
    }
    private val DFT_SIN = Array(BINS) { k ->
        DoubleArray(FFT_N) { n -> sin(2.0 * PI * k * n / FFT_N) }
    }

    fun analyze(pcmChunks: List<ByteArray>): Result {
        if (pcmChunks.isEmpty()) {
            return Result(false, 0.0, 0.0, 0.0, "empty")
        }

        val totalSamples = pcmChunks.sumOf { it.size / 2 }
        if (totalSamples < FRAME_LEN * 5) {
            return Result(false, 0.0, 0.0, 0.0, "too_short")
        }

        val samples = ShortArray(totalSamples)
        var idx = 0
        for (chunk in pcmChunks) {
            var i = 0
            while (i + 1 < chunk.size && idx < totalSamples) {
                val s = (chunk[i].toInt() and 0xFF) or (chunk[i + 1].toInt() shl 8)
                samples[idx++] = s.toShort()
                i += 2
            }
        }

        // Compute per-frame RMS to measure dynamic range
        val frameCount = totalSamples / FRAME_LEN
        val rmsList = DoubleArray(frameCount)
        var maxRms = 0.0
        for (f in 0 until frameCount) {
            val base = f * FRAME_LEN
            var sumSq = 0.0
            for (i in 0 until FRAME_LEN) {
                val v = samples[base + i].toDouble()
                sumSq += v * v
            }
            val rms = sqrt(sumSq / FRAME_LEN)
            rmsList[f] = rms
            if (rms > maxRms) maxRms = rms
        }

        val activeThreshold = (maxRms * 0.15).coerceAtLeast(150.0)
        val activeRms = rmsList.filter { it >= activeThreshold }.sorted()
        val dynamicRangeDb = if (activeRms.size >= 4) {
            val p10 = activeRms[(activeRms.size * 0.10).toInt().coerceIn(0, activeRms.lastIndex)]
            val p90 = activeRms[(activeRms.size * 0.90).toInt().coerceIn(0, activeRms.lastIndex)]
            20.0 * (ln((p90 + 1.0) / (p10 + 1.0)) / ln(10.0))
        } else {
            12.0
        }

        // Average power spectrum over up to 12 evenly spaced active frames
        val activeIndices = (0 until frameCount).filter { rmsList[it] >= activeThreshold }
        if (activeIndices.isEmpty()) {
            return Result(false, 0.0, 0.0, dynamicRangeDb, "no_active_frames")
        }
        val step = (activeIndices.size / 12).coerceAtLeast(1)
        var lowEnergy = 0.0       // 80..260 Hz (missing on small phone speakers)
        var midEnergy = 0.0       // 260..1200 Hz
        var highMidEnergy = 0.0   // 1200..3600 Hz (emphasized on phone speakers)
        var totalEnergy = 0.0

        val binHz = SAMPLE_RATE.toDouble() / FFT_N
        for (k in activeIndices.indices step step) {
            val f = activeIndices[k]
            val base = f * FRAME_LEN
            for (b in 1 until BINS) {
                val freq = b * binHz
                if (freq > 4200.0) break
                val cosRow = DFT_COS[b]
                val sinRow = DFT_SIN[b]
                var re = 0.0
                var im = 0.0
                for (n in 0 until FFT_N) {
                    val v = samples[base + n].toDouble()
                    re += v * cosRow[n]
                    im -= v * sinRow[n]
                }
                val p = re * re + im * im
                totalEnergy += p
                when {
                    freq in 80.0..260.0 -> lowEnergy += p
                    freq in 260.0..1200.0 -> midEnergy += p
                    freq in 1200.0..3600.0 -> highMidEnergy += p
                }
            }
        }

        if (totalEnergy <= 1e-6) {
            return Result(false, 0.0, 0.0, dynamicRangeDb, "zero_energy")
        }

        val lowRatio = lowEnergy / totalEnergy
        val highMidRatio = highMidEnergy / totalEnergy

        // Flag replay only when BOTH signals agree strongly:
        // very little chest/fundamental low-end AND heavily concentrated upper-mid speaker energy.
        val isLikelyReplay = lowRatio < 0.035 && highMidRatio > 0.58 && dynamicRangeDb < 14.0
        val reason = if (isLikelyReplay) {
            "speaker_rolloff_and_compressed"
        } else {
            "pass"
        }
        return Result(
            isLikelyReplay = isLikelyReplay,
            lowBandRatio = lowRatio,
            highMidRatio = highMidRatio,
            dynamicRangeDb = dynamicRangeDb,
            reason = reason
        )
    }
}
