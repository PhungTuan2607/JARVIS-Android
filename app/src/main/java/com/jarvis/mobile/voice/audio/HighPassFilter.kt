package com.jarvis.mobile.voice.audio

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * 100Hz 1st-order IIR High-Pass Filter DSP for 16kHz PCM audio (Section 3.2 of JARVIS_PROJECT.md).
 * Removes low-frequency wind rumble, mic pop, and mechanical vibration.
 */
class HighPassFilter(
    sampleRate: Int = 16000,
    cutoffHz: Float = 100f
) {
    private val alpha: Float

    private var prevInput = 0f
    private var prevOutput = 0f

    init {
        val dt = 1f / sampleRate
        val rc = 1f / (2f * Math.PI.toFloat() * cutoffHz)
        alpha = rc / (rc + dt)
    }

    /**
     * Processes raw 16-bit Little-Endian PCM byte array and returns filtered PCM byte array.
     */
    fun process(pcmBytes: ByteArray): ByteArray {
        if (pcmBytes.size < 2) return pcmBytes

        val numShorts = pcmBytes.size / 2
        val shorts = ShortArray(numShorts)
        ByteBuffer.wrap(pcmBytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(shorts)

        for (i in 0 until numShorts) {
            val input = shorts[i].toFloat()
            val output = alpha * (prevOutput + input - prevInput)

            prevInput = input
            prevOutput = output

            shorts[i] = output.coerceIn(-32768f, 32767f).toInt().toShort()
        }

        val outBytes = ByteArray(pcmBytes.size)
        ByteBuffer.wrap(outBytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(shorts)
        return outBytes
    }

    fun reset() {
        prevInput = 0f
        prevOutput = 0f
    }
}
