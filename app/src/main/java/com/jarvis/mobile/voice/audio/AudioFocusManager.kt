package com.jarvis.mobile.voice.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.util.Log

/**
 * AudioFocusManager manages Audio Focus requests for J.A.R.V.I.S.
 * Requests AUDIOFOCUS_GAIN_TRANSIENT with USAGE_ASSISTANT so that apps like YouTube, TikTok,
 * Spotify immediately PAUSE or DUCK their audio when J.A.R.V.I.S speaks/listens,
 * and RESUME playback smoothly when J.A.R.V.I.S finishes.
 */
class AudioFocusManager private constructor(context: Context) {

    companion object {
        private const val TAG = "AudioFocusManager"

        @Volatile
        private var INSTANCE: AudioFocusManager? = null

        fun getInstance(context: Context): AudioFocusManager {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: AudioFocusManager(context.applicationContext).also { INSTANCE = it }
            }
        }
    }

    private val audioManager = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var focusRequest: AudioFocusRequest? = null
    private var hasFocus = false
    private var currentUsage: Int? = null
    private var currentFocusGain: Int? = null

    private val focusChangeListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        Log.d(TAG, "Audio focus change: $focusChange")
        when (focusChange) {
            AudioManager.AUDIOFOCUS_LOSS,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                hasFocus = false
                currentUsage = null
                currentFocusGain = null
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                hasFocus = true
            }
        }
    }

    fun requestFocus(
        usage: Int = AudioAttributes.USAGE_ASSISTANT,
        focusGain: Int = AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
    ): Boolean {
        if (hasFocus && currentUsage == usage && currentFocusGain == focusGain) return true

        val attributes = AudioAttributes.Builder()
            .setUsage(usage)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()

        val result = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val request = AudioFocusRequest.Builder(focusGain)
                .setAudioAttributes(attributes)
                .setAcceptsDelayedFocusGain(false)
                .setWillPauseWhenDucked(false)
                .setOnAudioFocusChangeListener(focusChangeListener)
                .build()
            focusRequest = request
            audioManager.requestAudioFocus(request)
        } else {
            val legacyStream = if (usage == AudioAttributes.USAGE_ALARM) {
                AudioManager.STREAM_ALARM
            } else {
                AudioManager.STREAM_MUSIC
            }
            @Suppress("DEPRECATION")
            audioManager.requestAudioFocus(
                focusChangeListener,
                legacyStream,
                focusGain
            )
        }

        hasFocus = (result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
        if (hasFocus) {
            currentUsage = usage
            currentFocusGain = focusGain
        }
        Log.i(TAG, "Requested Audio Focus (usage=$usage, gain=$focusGain): granted=$hasFocus (result=$result)")
        return hasFocus
    }

    fun abandonFocus() {
        if (!hasFocus) return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let {
                audioManager.abandonAudioFocusRequest(it)
            }
            focusRequest = null
        } else {
            @Suppress("DEPRECATION")
            audioManager.abandonAudioFocus(focusChangeListener)
        }

        hasFocus = false
        currentUsage = null
        currentFocusGain = null
        Log.i(TAG, "Abandoned Audio Focus (Media apps like YouTube/TikTok can resume)")
    }
}
