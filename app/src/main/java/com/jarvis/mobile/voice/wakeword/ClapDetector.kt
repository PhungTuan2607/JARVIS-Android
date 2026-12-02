package com.jarvis.mobile.voice.wakeword

import android.util.Log
import com.jarvis.mobile.voice.audio.AudioPipeline
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

/**
 * 2-Clap Fallback Detector Implementation.
 * Detects exactly 2 clap acoustic bursts separated by 200ms - 600ms, followed by >= 500ms silence.
 */
class ClapDetector(
    private val minClapIntervalMs: Long = 200L,
    private val maxClapIntervalMs: Long = 600L,
    private val postClapSilenceMs: Long = 500L,
    private val clapEnergyThresholdRms: Double = 1500.0,
    private val cooldownMs: Long = 2000L,
    private val onClapDetected: (() -> Unit)? = null
) : WakeWordDetector {

    companion object {
        private const val TAG = "ClapDetector"
    }

    @Volatile
    private var isRunning = false

    private var job: Job? = null
    private val scope = CoroutineScope(Dispatchers.Default)

    private val clapTimestamps = mutableListOf<Long>()
    private var lastTriggerTimeMs = 0L
    private var prevRms = 100.0

    override fun startListening(audioPipeline: AudioPipeline, listener: WakeWordDetector.Listener) {
        if (isRunning) return
        isRunning = true

        job = scope.launch {
            audioPipeline.pcmFlow.collect { chunk ->
                if (!isRunning) return@collect

                val shorts = byteArrayToShortArray(chunk.data)
                val currentRms = calculateRms(shorts)
                val now = chunk.timestampMs

                // 1. Log RMS for debugging acoustic energy spikes
                if (currentRms > 800.0) {
                    Log.d(TAG, "rms=$currentRms prev=$prevRms")
                }

                // 2. Clap Spike Detection: Sudden energy spike (> 4x prev energy AND > clapEnergyThresholdRms)
                val isClapSpike = (currentRms > prevRms * 4.0) && (currentRms > clapEnergyThresholdRms)
                prevRms = 0.8 * prevRms + 0.2 * currentRms

                if (isClapSpike && (now - lastTriggerTimeMs > cooldownMs)) {
                    val lastClap = clapTimestamps.lastOrNull()
                    if (lastClap == null || (now - lastClap) >= minClapIntervalMs) {
                        clapTimestamps.add(now)
                        Log.d(TAG, "Clap burst detected at $now (count=${clapTimestamps.size})")
                        onClapDetected?.invoke()
                    }
                }

                // 3. Cleanup timeout BEFORE evaluating sequence
                if (clapTimestamps.isNotEmpty()) {
                    val firstClap = clapTimestamps[0]
                    if (now - firstClap > (maxClapIntervalMs + postClapSilenceMs + 200L)) {
                        Log.d(TAG, "Clap window timeout -> clearing timestamps")
                        clapTimestamps.clear()
                    }
                }

                // 4. Evaluate clap sequence
                if (clapTimestamps.size == 2) {
                    val interval = clapTimestamps[1] - clapTimestamps[0]
                    val silenceDuration = now - clapTimestamps[1]

                    if (interval in minClapIntervalMs..maxClapIntervalMs && silenceDuration >= postClapSilenceMs) {
                        lastTriggerTimeMs = now
                        clapTimestamps.clear()

                        Log.i(TAG, "2-Clap Sequence Verified at $now (interval=${interval}ms)")
                        listener.onWakeWordDetected(
                            detectedTimestampMs = now,
                            keywordStartTimestampMs = (now - 1200L).coerceAtLeast(0L)
                        )
                    }
                } else if (clapTimestamps.size >= 3) {
                    Log.w(TAG, "3rd clap detected in window -> Canceling clap sequence")
                    clapTimestamps.clear()
                }
            }
        }
    }

    private fun byteArrayToShortArray(byteArray: ByteArray): ShortArray {
        val shorts = ShortArray(byteArray.size / 2)
        ByteBuffer.wrap(byteArray).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(shorts)
        return shorts
    }

    private fun calculateRms(buffer: ShortArray): Double {
        if (buffer.isEmpty()) return 0.0
        var sum = 0.0
        for (sample in buffer) {
            sum += sample * sample
        }
        return sqrt(sum / buffer.size)
    }

    override fun stopListening() {
        isRunning = false
        job?.cancel()
        job = null
        clapTimestamps.clear()
    }

    override fun release() {
        stopListening()
    }

    override fun isListening(): Boolean = isRunning
}
