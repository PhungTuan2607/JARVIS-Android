package com.jarvis.mobile.voice.wakeword

import android.util.Log
import com.jarvis.mobile.voice.audio.AudioPipeline
import com.jarvis.mobile.voice.audio.AudioUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/**
 * 2-Clap Fallback Detector Implementation.
 * Detects exactly 2 clap acoustic bursts separated by 200ms - 600ms, followed by >= 500ms silence.
 */
class ClapDetector(
    private val minClapIntervalMs: Long = 200L,
    private val maxClapIntervalMs: Long = 600L,
    private val postClapSilenceMs: Long = 500L,
    private val clapEnergyThresholdRms: Double = 2800.0,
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
    private var consecutiveHighChunks = 0

    override fun startListening(audioPipeline: AudioPipeline, listener: WakeWordDetector.Listener) {
        if (isRunning) return
        isRunning = true
        consecutiveHighChunks = 0

        job = scope.launch {
            audioPipeline.pcmFlow.collect { chunk ->
                if (!isRunning) return@collect

                val shorts = byteArrayToShortArray(chunk.data)
                val currentRms = AudioUtils.computeRms(shorts)
                val peak = computePeak(shorts)
                val zcr = computeZeroCrossingRate(shorts)
                val crestFactor = if (currentRms > 0) peak / currentRms else 0.0
                val now = chunk.timestampMs

                // 1. Continuous sound / voice rejection:
                // If sound energy stays high across consecutive chunks (> 80ms total), it's speech/voice, NOT a short clap burst.
                if (currentRms > clapEnergyThresholdRms * 0.5) {
                    consecutiveHighChunks++
                } else {
                    consecutiveHighChunks = 0
                }

                if (consecutiveHighChunks > 4) {
                    // Sustained high energy detected -> Cancel any pending clap sequence (it was speech)
                    if (clapTimestamps.isNotEmpty()) {
                        Log.d(TAG, "Speech / sustained noise detected -> clearing clap candidates")
                        clapTimestamps.clear()
                    }
                }

                // 2. Clap Spike Detection:
                // Must have sharp energy rise (> 3.5x prev energy), high RMS (> clapEnergyThresholdRms),
                // high crest factor (peak/RMS >= 2.5), high zero-crossing rate (zcr >= 0.10),
                // and NOT be part of sustained speech (consecutiveHighChunks <= 3).
                val isClapSpike = (currentRms > prevRms * 3.5) &&
                        (currentRms > clapEnergyThresholdRms) &&
                        (crestFactor >= 2.5) &&
                        (zcr >= 0.10) &&
                        (consecutiveHighChunks <= 3)

                prevRms = 0.8 * prevRms + 0.2 * currentRms

                if (isClapSpike && (now - lastTriggerTimeMs > cooldownMs)) {
                    val lastClap = clapTimestamps.lastOrNull()
                    if (lastClap == null || (now - lastClap) >= minClapIntervalMs) {
                        clapTimestamps.add(now)
                        Log.d(TAG, "Clap burst detected at $now (count=${clapTimestamps.size}, crest=${"%.2f".format(crestFactor)}, zcr=${"%.2f".format(zcr)})")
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

    private fun computePeak(shorts: ShortArray): Double {
        if (shorts.isEmpty()) return 0.0
        var maxVal = 0
        for (s in shorts) {
            val absVal = abs(s.toInt())
            if (absVal > maxVal) maxVal = absVal
        }
        return maxVal.toDouble()
    }

    private fun computeZeroCrossingRate(shorts: ShortArray): Double {
        if (shorts.size < 2) return 0.0
        var crossings = 0
        for (i in 1 until shorts.size) {
            if ((shorts[i] >= 0 && shorts[i - 1] < 0) || (shorts[i] < 0 && shorts[i - 1] >= 0)) {
                crossings++
            }
        }
        return crossings.toDouble() / (shorts.size - 1)
    }

    private fun byteArrayToShortArray(byteArray: ByteArray): ShortArray {
        val shorts = ShortArray(byteArray.size / 2)
        ByteBuffer.wrap(byteArray).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(shorts)
        return shorts
    }

    override fun stopListening() {
        isRunning = false
        job?.cancel()
        job = null
        clapTimestamps.clear()
        consecutiveHighChunks = 0
    }

    override fun release() {
        stopListening()
    }

    override fun isListening(): Boolean = isRunning
}
