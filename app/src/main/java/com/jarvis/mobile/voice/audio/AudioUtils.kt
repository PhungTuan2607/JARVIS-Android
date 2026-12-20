package com.jarvis.mobile.voice.audio

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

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
}
