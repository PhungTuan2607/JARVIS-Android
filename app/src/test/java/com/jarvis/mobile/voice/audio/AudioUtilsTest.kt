package com.jarvis.mobile.voice.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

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

    private fun pcmChunk(samples: ShortArray): ByteArray {
        val buffer = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (s in samples) buffer.putShort(s)
        return buffer.array()
    }

    private fun toneSamples(amplitude: Int, frequencyHz: Double, count: Int = 320): ShortArray =
        ShortArray(count) { i ->
            (amplitude * sin(2.0 * PI * frequencyHz * i / 16000.0)).toInt().toShort()
        }

    @Test
    fun voicingPeriodicitySeparatesVoicedToneFromNoise() {
        val tone = toneSamples(amplitude = 3000, frequencyHz = 150.0, count = 1280)
        val random = Random(7)
        val noise = ShortArray(1280) { random.nextInt(-2500, 2500).toShort() }

        assertTrue(AudioUtils.computeVoicingPeriodicity(tone) > 0.70)
        assertTrue(AudioUtils.computeVoicingPeriodicity(noise) < 0.25)
    }

    @Test
    fun voicedRatioUsesWholeWindowNotOnlyActiveFrames() {
        val voiced = pcmChunk(toneSamples(amplitude = 3000, frequencyHz = 150.0))
        val silent = ByteArray(640)
        val chunks = List(20) { if (it == 0) voiced else silent }

        val result = AudioUtils.hasSpeechEnergy(
            chunks = chunks,
            noiseFloorRms = 50.0,
            minRmsThreshold = 250.0,
            minSpeechFrames = 1
        )

        assertEquals(1, result.speechFrameCount)
        assertEquals(0.05, result.voicedRatio, 0.001)
        assertEquals(20L, result.speechDurationMs)
    }

    @Test
    fun windDominatedRejectsSustainedNoiseButAcceptsPeriodicSpeech() {
        val noiseChunks = List(50) { index ->
            val random = Random(11 + index)
            pcmChunk(ShortArray(320) { random.nextInt(-2500, 2500).toShort() })
        }
        val toneChunks = List(50) { pcmChunk(toneSamples(amplitude = 3000, frequencyHz = 150.0)) }

        assertTrue(AudioUtils.isWindDominated(noiseChunks, noiseFloorRms = 50.0))
        assertFalse(AudioUtils.isWindDominated(toneChunks, noiseFloorRms = 50.0))

        val speech = AudioUtils.hasSpeechEnergy(
            chunks = toneChunks,
            noiseFloorRms = 50.0,
            minRmsThreshold = 250.0,
            minSpeechFrames = 3,
            minSpeechDurationMs = 160L
        )
        assertTrue(speech.hasSpeech)
    }
}
