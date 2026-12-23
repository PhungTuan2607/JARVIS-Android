package com.jarvis.mobile.voice.audio

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

data class SpeechEnergyResult(
    val hasSpeech: Boolean,
    val maxRms: Double,
    val speechFrameCount: Int,
    val noiseFloorRms: Double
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

    fun hasSpeechEnergy(
        chunks: List<ByteArray>,
        noiseFloorRms: Double = 50.0,
        minRmsThreshold: Double = 300.0,
        minSpeechFrames: Int = 3
    ): SpeechEnergyResult {
        if (chunks.isEmpty()) {
            return SpeechEnergyResult(false, 0.0, 0, noiseFloorRms)
        }

        var maxRms = 0.0
        var speechFrameCount = 0
        val speechEnergyCutoff = maxOf(minRmsThreshold, noiseFloorRms * 1.8)

        for (chunk in chunks) {
            val rms = computeRms(chunk)
            if (rms > maxRms) maxRms = rms
            if (rms >= speechEnergyCutoff) {
                speechFrameCount++
            }
        }

        val hasSpeech = maxRms >= minRmsThreshold && speechFrameCount >= minSpeechFrames
        return SpeechEnergyResult(hasSpeech, maxRms, speechFrameCount, noiseFloorRms)
    }
}
