package com.jarvis.mobile.voice.verifier

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class VoiceTraitAnalyzerTest {

    private fun sineWave(
        freqHz: Double,
        durationMs: Int = 500,
        sampleRate: Int = 16_000,
        amplitude: Double = 3000.0
    ): ShortArray {
        val count = (sampleRate * durationMs) / 1000
        return ShortArray(count) { i ->
            (amplitude * sin(2.0 * PI * freqHz * i / sampleRate)).toInt().toShort()
        }
    }

    @Test
    fun lowPitchWaveClassifiedAsMale() {
        val samples = sineWave(freqHz = 115.0, amplitude = 2500.0)
        val result = VoiceTraitAnalyzer.analyze(samples)

        assertEquals(EstimatedGender.MALE, result.gender)
        assertTrue("Expected pitch near 115Hz, got ${result.estimatedPitchHz}", result.estimatedPitchHz in 105.0..125.0)
        assertTrue(result.confidence > 0.3f)
        assertEquals(SpeechEnergyLevel.NORMAL, result.energyLevel)
    }

    @Test
    fun highPitchWaveClassifiedAsFemale() {
        val samples = sineWave(freqHz = 225.0, amplitude = 2500.0)
        val result = VoiceTraitAnalyzer.analyze(samples)

        assertEquals(EstimatedGender.FEMALE, result.gender)
        assertTrue("Expected pitch near 225Hz, got ${result.estimatedPitchHz}", result.estimatedPitchHz in 210.0..240.0)
        assertTrue(result.confidence > 0.3f)
    }

    @Test
    fun overlapBandReturnsUnknownGender() {
        val samples = sineWave(freqHz = 170.0, amplitude = 2500.0)
        val result = VoiceTraitAnalyzer.analyze(samples)

        assertEquals(EstimatedGender.UNKNOWN, result.gender)
    }

    @Test
    fun silenceReturnsUnknownAndQuietEnergy() {
        val silence = ShortArray(8000)
        val result = VoiceTraitAnalyzer.analyze(silence)

        assertEquals(EstimatedGender.UNKNOWN, result.gender)
        assertEquals(SpeechEnergyLevel.QUIET, result.energyLevel)
        assertEquals(0, result.voicedFrameCount)
    }

    @Test
    fun loudAmplitudeDetectedAsLoud() {
        val loud = sineWave(freqHz = 120.0, amplitude = 8000.0)
        val result = VoiceTraitAnalyzer.analyze(loud)

        assertEquals(SpeechEnergyLevel.LOUD, result.energyLevel)
    }
}
