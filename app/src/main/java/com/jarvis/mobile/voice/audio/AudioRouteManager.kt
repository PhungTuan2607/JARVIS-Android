package com.jarvis.mobile.voice.audio

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaRecorder
import android.os.Build
import android.util.Log
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

enum class AudioRouteState {
    STANDBY,
    LISTENING_BT,
    LISTENING_PHONE,
    THINKING,
    SPEAKING,
    CALL,
    MUTED
}

/**
 * Single source of truth for J.A.R.V.I.S audio routing across WakeWord, STT, TTS, and Calls.
 */
class AudioRouteManager private constructor(private val appContext: Context) {

    companion object {
        private const val TAG = "AudioRouteManager"

        @Volatile
        private var INSTANCE: AudioRouteManager? = null

        fun getInstance(context: Context): AudioRouteManager {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: AudioRouteManager(context.applicationContext).also { INSTANCE = it }
            }
        }
    }

    private val router = BluetoothAudioRouter(appContext)
    private val audioManager =
        appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val routeLock = Any()

    @Volatile
    private var currentRoute: AudioRouteState = AudioRouteState.STANDBY

    fun applyForState(state: AudioRouteState) {
        synchronized(routeLock) {
            if (state == currentRoute) return
            Log.i(TAG, "applyForState: $currentRoute -> $state")
            when (state) {
                AudioRouteState.LISTENING_BT -> router.routeForVoiceInput()
                AudioRouteState.CALL -> router.routeForCall()
                AudioRouteState.STANDBY,
                AudioRouteState.LISTENING_PHONE,
                AudioRouteState.THINKING,
                AudioRouteState.SPEAKING,
                AudioRouteState.MUTED -> router.restoreNormalRouting()
            }
            currentRoute = state
        }
    }

    fun resolveListeningState(): AudioRouteState {
        return if (router.isHeadsetConnected()) {
            AudioRouteState.LISTENING_BT
        } else {
            AudioRouteState.LISTENING_PHONE
        }
    }

    fun currentState(): AudioRouteState = currentRoute

    fun isScoActive(): Boolean = router.isScoActuallyActive()

    fun getAudioSourceForRecording(): Int {
        return if (currentRoute == AudioRouteState.LISTENING_BT && isScoActive()) {
            MediaRecorder.AudioSource.VOICE_COMMUNICATION
        } else {
            MediaRecorder.AudioSource.VOICE_RECOGNITION
        }
    }

    /**
     * Waits for Bluetooth SCO / communication device to become active using system callbacks
     * instead of arbitrary fixed delays.
     */
    suspend fun awaitScoReady(timeoutMs: Long = 1200L): Boolean {
        if (isScoActive()) return true

        return withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine { cont ->
                val cleanedUp = AtomicBoolean(false)

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    lateinit var listener: AudioManager.OnCommunicationDeviceChangedListener
                    val cleanup = {
                        if (cleanedUp.compareAndSet(false, true)) {
                            runCatching {
                                audioManager.removeOnCommunicationDeviceChangedListener(listener)
                            }
                        }
                    }

                    listener = AudioManager.OnCommunicationDeviceChangedListener { device ->
                        val active = device != null && (
                            device.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                                device.type == AudioDeviceInfo.TYPE_BLE_HEADSET
                            )
                        if (active) {
                            cleanup()
                            if (cont.isActive) cont.resume(true)
                        }
                    }

                    audioManager.addOnCommunicationDeviceChangedListener(
                        appContext.mainExecutor,
                        listener
                    )
                    cont.invokeOnCancellation { cleanup() }

                    if (isScoActive()) {
                        cleanup()
                        if (cont.isActive) cont.resume(true)
                    }
                } else {
                    lateinit var receiver: BroadcastReceiver
                    val cleanup = {
                        if (cleanedUp.compareAndSet(false, true)) {
                            runCatching {
                                appContext.unregisterReceiver(receiver)
                            }
                        }
                    }

                    receiver = object : BroadcastReceiver() {
                        override fun onReceive(context: Context?, intent: Intent?) {
                            if (intent?.action == AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED) {
                                @Suppress("DEPRECATION")
                                val scoState = intent.getIntExtra(
                                    AudioManager.EXTRA_SCO_AUDIO_STATE,
                                    AudioManager.SCO_AUDIO_STATE_DISCONNECTED
                                )
                                @Suppress("DEPRECATION")
                                if (scoState == AudioManager.SCO_AUDIO_STATE_CONNECTED) {
                                    cleanup()
                                    if (cont.isActive) cont.resume(true)
                                }
                            }
                        }
                    }

                    @Suppress("DEPRECATION")
                    appContext.registerReceiver(
                        receiver,
                        IntentFilter(AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED)
                    )
                    cont.invokeOnCancellation { cleanup() }

                    if (isScoActive()) {
                        cleanup()
                        if (cont.isActive) cont.resume(true)
                    }
                }
            }
        } ?: isScoActive()
    }
}
