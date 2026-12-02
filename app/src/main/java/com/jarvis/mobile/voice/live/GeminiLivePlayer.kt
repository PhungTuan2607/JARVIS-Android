package com.jarvis.mobile.voice.live

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.concurrent.thread

/**
 * Real-time PCM Audio Player for Gemini Live API audio chunks (Section 3.10 of JARVIS_PROJECT.md).
 * Plays 24kHz 16-bit mono PCM stream using low-latency AudioTrack.
 */
class GeminiLivePlayer(
    private val sampleRate: Int = 24000
) {
    companion object {
        private const val TAG = "GeminiLivePlayer"
    }

    private var audioTrack: AudioTrack? = null
    private val audioQueue = ConcurrentLinkedQueue<ByteArray>()
    @Volatile
    private var isPlaying = false
    private var playThread: Thread? = null

    fun start() {
        if (isPlaying) return

        val minBufferSize = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )

        val bufferSize = if (minBufferSize > 0) minBufferSize * 2 else 8192

        try {
            audioTrack = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(bufferSize)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()

            audioTrack?.play()
            isPlaying = true

            playThread = thread(start = true, name = "GeminiLivePlayerThread") {
                while (isPlaying) {
                    val chunk = audioQueue.poll()
                    if (chunk != null) {
                        audioTrack?.write(chunk, 0, chunk.size)
                    } else {
                        try {
                            Thread.sleep(10)
                        } catch (_: InterruptedException) {
                            break
                        }
                    }
                }
            }
            Log.i(TAG, "GeminiLivePlayer started ($sampleRate Hz)")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialize AudioTrack: ${e.message}", e)
        }
    }

    fun playChunk(pcmData: ByteArray) {
        if (!isPlaying) start()
        audioQueue.add(pcmData)
    }

    fun stop() {
        isPlaying = false
        audioQueue.clear()
        try {
            audioTrack?.stop()
            audioTrack?.release()
        } catch (e: Exception) {
            Log.w(TAG, "Error stopping AudioTrack: ${e.message}")
        }
        audioTrack = null
        playThread?.interrupt()
        playThread = null
        Log.i(TAG, "GeminiLivePlayer stopped")
    }

    fun clearQueue() {
        audioQueue.clear()
    }
}
