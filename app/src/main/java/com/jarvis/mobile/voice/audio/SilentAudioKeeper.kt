package com.jarvis.mobile.voice.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * SilentAudioKeeper plays silent 8kHz 16-bit PCM audio track in background
 * so Android OS marks the MediaSession as actively PLAYING and delivers
 * headset media button keyevents to J.A.R.V.I.S.
 */
class SilentAudioKeeper {

    companion object {
        private const val TAG = "SilentAudioKeeper"
        private const val SAMPLE_RATE = 8000
    }

    private var audioTrack: AudioTrack? = null
    private var job: Job? = null
    private val scope = CoroutineScope(Dispatchers.IO)
    @Volatile private var isPlaying = false

    fun start() {
        if (isPlaying) return
        isPlaying = true

        job = scope.launch {
            try {
                val minBufferSize = AudioTrack.getMinBufferSize(
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                )

                val attributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()

                val format = AudioFormat.Builder()
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .build()

                val bufferSize = minBufferSize.coerceAtLeast(1024)

                val track = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    AudioTrack.Builder()
                        .setAudioAttributes(attributes)
                        .setAudioFormat(format)
                        .setBufferSizeInBytes(bufferSize)
                        .setTransferMode(AudioTrack.MODE_STREAM)
                        .build()
                } else {
                    @Suppress("DEPRECATION")
                    AudioTrack(
                        AudioManager.STREAM_MUSIC,
                        SAMPLE_RATE,
                        AudioFormat.CHANNEL_OUT_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                        bufferSize,
                        AudioTrack.MODE_STREAM
                    )
                }

                audioTrack = track
                track.play()
                Log.i(TAG, "SilentAudioKeeper started playing silent stream to keep MediaSession active")

                val silentBuffer = ByteArray(bufferSize) // ByteArray defaults to zeros

                while (isActive && isPlaying) {
                    val written = track.write(silentBuffer, 0, silentBuffer.size)
                    if (written < 0) {
                        Log.w(TAG, "Error writing silent buffer to AudioTrack: $written")
                        break
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error in SilentAudioKeeper: ${e.message}", e)
            }
        }
    }

    fun stop() {
        isPlaying = false
        job?.cancel()
        job = null
        try {
            audioTrack?.stop()
            audioTrack?.release()
        } catch (e: Exception) {
            Log.w(TAG, "Error stopping SilentAudioKeeper AudioTrack: ${e.message}")
        }
        audioTrack = null
        Log.i(TAG, "SilentAudioKeeper stopped")
    }
}
