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
 * AudioRecord / AudioPipeline Energy Fallback Wake Word Detector.
 */
class AudioRecordWakeWordDetector(
    private val sensitivityThresholdRms: Double = 6000.0,
    private val debounceIntervalMs: Long = 2500L
) : WakeWordDetector {

    companion object {
        private const val TAG = "AudioRecordWWD"
    }

    @Volatile
    private var isRunning = false

    private var pipelineJob: Job? = null
    private val scope = CoroutineScope(Dispatchers.IO)
    private var lastTriggerTimeMs = 0L

    override fun startListening(audioPipeline: AudioPipeline, listener: WakeWordDetector.Listener) {
        if (isRunning) return
        isRunning = true

        pipelineJob = scope.launch {
            audioPipeline.pcmFlow.collect { chunk ->
                if (!isRunning) return@collect

                val shortArray = byteArrayToShortArray(chunk.data)
                val rms = calculateRms(shortArray)
                val now = chunk.timestampMs

                if (rms > sensitivityThresholdRms && (now - lastTriggerTimeMs) > debounceIntervalMs) {
                    lastTriggerTimeMs = now
                    Log.d(TAG, "Energy threshold wake word triggered at timestamp=$now with RMS=$rms")

                    val keywordStartMs = (now - 1500L).coerceAtLeast(0L)
                    listener.onWakeWordDetected(
                        detectedTimestampMs = now,
                        keywordStartTimestampMs = keywordStartMs
                    )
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
        pipelineJob?.cancel()
        pipelineJob = null
    }

    override fun release() {
        stopListening()
    }

    override fun isListening(): Boolean = isRunning
}
