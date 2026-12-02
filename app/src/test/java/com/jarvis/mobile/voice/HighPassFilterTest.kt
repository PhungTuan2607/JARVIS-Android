package com.jarvis.mobile.voice

import com.jarvis.mobile.voice.audio.HighPassFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class HighPassFilterTest {

    @Test
    fun testHighPassFilterProcessing() {
        val filter = HighPassFilter(sampleRate = 16000, cutoffHz = 100f)

        // Create 100 DC offset PCM samples (0Hz frequency)
        val pcm = ByteArray(200)
        val shorts = ShortArray(100) { 10000.toShort() } // Constant DC level
        ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(shorts)

        val filtered = filter.process(pcm)
        assertNotNull(filtered)
        assertEquals(200, filtered.size)

        // Read output shorts
        val outShorts = ShortArray(100)
        ByteBuffer.wrap(filtered).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(outShorts)

        // High pass filter suppresses constant DC offset over time
        val lastOutputAbs = Math.abs(outShorts.last().toInt())
        val firstOutputAbs = Math.abs(outShorts.first().toInt())

        assert(lastOutputAbs < firstOutputAbs)
    }
}
