package com.jarvis.mobile.voice.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.log10

data class PcmChunk(
    val data: ByteArray,
    val sequenceNumber: Long,
    val timestampMs: Long
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false

        other as PcmChunk

        if (!data.contentEquals(other.data)) return false
        if (sequenceNumber != other.sequenceNumber) return false
        if (timestampMs != other.timestampMs) return false

        return true
    }

    override fun hashCode(): Int {
        var result = data.contentHashCode()
        result = 31 * result + sequenceNumber.hashCode()
        result = 31 * result + timestampMs.hashCode()
        return result
    }
}

/**
 * AudioPipeline owns the single AudioRecord instance for J.A.R.V.I.S.
 * Broadcasts PCM chunks via non-blocking SharedFlow, maintains Pre-roll Ring Buffer,
 * and tracks real-time Noise Floor & SNR dB (Section 3.2 of JARVIS_PROJECT.md).
 */
class AudioPipeline(
    private val sampleRate: Int = 16000,
    private val chunkSizeMs: Int = 20,
    private val preRollCapacityMs: Long = 2500L
) {

    companion object {
        private const val TAG = "AudioPipeline"
    }

    @Volatile
    private var isRunning = false

    private var audioRecord: AudioRecord? = null
    private var noiseSuppressor: NoiseSuppressor? = null
    private var echoCanceler: AcousticEchoCanceler? = null
    private var gainControl: AutomaticGainControl? = null
    private val highPassFilter = HighPassFilter(sampleRate = sampleRate, cutoffHz = 100f)

    private var recordingJob: Job? = null
    private val scope = CoroutineScope(Dispatchers.IO)

    private val _pcmFlow = MutableSharedFlow<PcmChunk>(
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val pcmFlow: SharedFlow<PcmChunk> = _pcmFlow.asSharedFlow()

    private val preRollQueue = ConcurrentLinkedQueue<PcmChunk>()
    private val noiseRmsWindow = ConcurrentLinkedQueue<Double>()

    @Volatile
    private var currentSequenceNumber = 0L

    @Volatile
    var currentRms: Double = 0.0
        private set

    @Volatile
    var ambientNoiseFloorRms: Double = 50.0
        private set

    /**
     * Robust rolling noise estimate. The old EMA only adapted when rms < floor * 1.5, so
     * continuous wind/loud noise could never raise the floor. A 2-second rolling low percentile
     * adapts to sustained noise while still following the quiet gaps between speech frames.
     */
    private fun updateAmbientNoiseFloor(rms: Double) {
        noiseRmsWindow.add(rms)
        while (noiseRmsWindow.size > 100) noiseRmsWindow.poll()
        if (noiseRmsWindow.size < 10) {
            ambientNoiseFloorRms = (ambientNoiseFloorRms * 0.9 + rms * 0.1).coerceAtLeast(30.0)
            return
        }
        val sorted = noiseRmsWindow.sorted()
        val idx = ((sorted.size - 1) * 0.20).toInt()
        ambientNoiseFloorRms = sorted[idx].coerceAtLeast(30.0)
    }

    val snrDb: Double
        get() {
            val noise = ambientNoiseFloorRms.coerceAtLeast(1.0)
            val signal = currentRms.coerceAtLeast(noise)
            return 20.0 * log10(signal / noise)
        }

    val isEnvironmentNoisy: Boolean
        get() = ambientNoiseFloorRms > 600.0 || (currentRms > 1000.0 && snrDb < 4.0)

    val isExtremeNoiseFloor: Boolean
        get() = ambientNoiseFloorRms > 1200.0

    @SuppressLint("MissingPermission")
    fun start() {
        if (isRunning) return

        val minBufferSize = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )

        if (minBufferSize == AudioRecord.ERROR || minBufferSize == AudioRecord.ERROR_BAD_VALUE) {
            Log.e(TAG, "Invalid AudioRecord buffer size")
            return
        }

        try {
            val bufferSize = minBufferSize * 2
            var activeSourceName = "VOICE_RECOGNITION"
            var record = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferSize
            )

            if (record.state != AudioRecord.STATE_INITIALIZED) {
                Log.w(TAG, "VOICE_RECOGNITION AudioRecord state not initialized, falling back to MIC")
                record.release()
                activeSourceName = "MIC"
                record = AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferSize
                )
            }

            audioRecord = record

            if (audioRecord?.state != AudioRecord.STATE_INITIALIZED) {
                Log.e(TAG, "AudioRecord state not initialized after fallback")
                release()
                return
            }

            // Do NOT attach hardware NS/AEC/AGC to the wake-word stream:
            // openWakeWord expects clean linear 16 kHz PCM, and Samsung's VOICE_COMMUNICATION
            // effects warp mel features and suppress wake-word consonants.
            audioRecord?.startRecording()
            isRunning = true

            val bytesPerChunk = (sampleRate * 2 * chunkSizeMs) / 1000 // 16-bit PCM = 2 bytes/sample
            val readBuffer = ByteArray(bytesPerChunk)

            recordingJob = scope.launch {
                var loggedFirstRead = false
                while (isRunning) {
                    val readBytes = audioRecord?.read(readBuffer, 0, readBuffer.size) ?: 0
                    if (!loggedFirstRead) {
                        loggedFirstRead = true
                        Log.i(TAG, "AudioPipeline first readBytes=$readBytes")
                    }
                    if (readBytes < 0) {
                        Log.w(TAG, "AudioPipeline read error code=$readBytes")
                        continue
                    }
                    if (readBytes > 0) {
                        val rawChunkData = readBuffer.copyOf(readBytes)
                        val chunkData = highPassFilter.process(rawChunkData)
                        val timestamp = System.currentTimeMillis()
                        val seq = ++currentSequenceNumber

                        val rms = AudioUtils.computeRms(chunkData)
                        currentRms = rms
                        updateAmbientNoiseFloor(rms)

                        val chunk = PcmChunk(
                            data = chunkData,
                            sequenceNumber = seq,
                            timestampMs = timestamp
                        )

                        // 1. Maintain Pre-roll Ring Buffer
                        preRollQueue.add(chunk)
                        cleanPreRollBuffer(timestamp)

                        // 2. Broadcast via SharedFlow
                        _pcmFlow.tryEmit(chunk)
                    }
                }
            }

            Log.i(TAG, "AudioPipeline started successfully at $sampleRate Hz (source=$activeSourceName, effects=off)")
        } catch (e: Exception) {
            Log.e(TAG, "Error starting AudioPipeline: ${e.message}", e)
            release()
        }
    }



    private fun cleanPreRollBuffer(currentTimestampMs: Long) {
        val cutoffMs = currentTimestampMs - preRollCapacityMs
        while (true) {
            val head = preRollQueue.peek() ?: break
            if (head.timestampMs < cutoffMs) {
                preRollQueue.poll()
            } else {
                break
            }
        }
    }

    /**
     * Returns the ambient noise floor RMS estimated over the recent ~2s audio buffer.
     * Falls back to the tracked EMA ambientNoiseFloorRms when the pre-roll queue is empty.
     */
    fun getNoiseFloorRms(windowMs: Long = 2000L): Double {
        val cutoffMs = System.currentTimeMillis() - windowMs
        val rmsValues = preRollQueue
            .asSequence()
            .filter { it.timestampMs >= cutoffMs }
            .map { AudioUtils.computeRms(it.data) }
            .filter { it > 0.0 }
            .sorted()
            .toList()
        if (rmsValues.isEmpty()) return ambientNoiseFloorRms
        // Use the lower quartile (25th percentile) as a speech-robust noise floor estimate
        val idx = (rmsValues.size * 0.25).toInt().coerceIn(0, rmsValues.lastIndex)
        return rmsValues[idx]
    }

    /**
     * Reads all PCM chunks stored in Pre-roll Ring Buffer since given timestamp.
     */
    fun readPcmSince(timestampMs: Long): List<ByteArray> {
        return preRollQueue.filter { it.timestampMs >= timestampMs }.map { it.data }
    }

    private fun attachAudioEffects(audioSessionId: Int) {
        try {
            if (NoiseSuppressor.isAvailable()) {
                noiseSuppressor = NoiseSuppressor.create(audioSessionId)?.apply {
                    enabled = true
                }
            }
            if (AcousticEchoCanceler.isAvailable()) {
                echoCanceler = AcousticEchoCanceler.create(audioSessionId)?.apply {
                    enabled = true
                }
            }
            if (AutomaticGainControl.isAvailable()) {
                gainControl = AutomaticGainControl.create(audioSessionId)?.apply {
                    enabled = true
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to attach AudioEffects: ${e.message}")
        }
    }

    fun stop() {
        isRunning = false
        recordingJob?.cancel()
        recordingJob = null

        try {
            if (audioRecord?.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                audioRecord?.stop()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Error stopping AudioRecord: ${e.message}")
        }
    }

    fun release() {
        stop()

        preRollQueue.clear()
        noiseRmsWindow.clear()
        ambientNoiseFloorRms = 50.0
        highPassFilter.reset()

        noiseSuppressor?.release()
        noiseSuppressor = null

        echoCanceler?.release()
        echoCanceler = null

        gainControl?.release()
        gainControl = null

        audioRecord?.release()
        audioRecord = null
    }

    fun isRunning(): Boolean = isRunning
}
