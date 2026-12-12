package com.jarvis.mobile.voice.audio

import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class AudioUtilsTest {

    @Test
    fun computeRmsEmptyShortsReturnsZero() {
        assertEquals(0.0, AudioUtils.computeRms(ShortArray(0)), 0.001)
    }

    @Test
    fun computeRmsEmptyBytesReturnsZero() {
        assertEquals(0.0, AudioUtils.computeRms(ByteArray(0)), 0.001)
    }

    @Test
    fun computeRmsValidShortsReturnsExpectedRms() {
        val shorts = shortArrayOf(100, -100, 100, -100)
        assertEquals(100.0, AudioUtils.computeRms(shorts), 0.001)
    }

    @Test
    fun computeRmsValidBytesReturnsExpectedRms() {
        val shorts = shortArrayOf(300, -300, 300, -300)
        val buffer = ByteBuffer.allocate(shorts.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (s in shorts) {
            buffer.putShort(s)
        }
        val bytes = buffer.array()
        assertEquals(300.0, AudioUtils.computeRms(bytes), 0.001)
    }
}
