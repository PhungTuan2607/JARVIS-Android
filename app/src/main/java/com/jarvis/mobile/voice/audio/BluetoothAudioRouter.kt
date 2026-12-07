package com.jarvis.mobile.voice.audio

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaRouter
import android.os.Build

/**
 * Routes audio output to a connected Bluetooth headset (SCO/A2DP/BLE) when available,
 * and restores normal audio routing when playback finishes.
 */
class BluetoothAudioRouter(context: Context) {

    private val appContext = context.applicationContext
    private val audioManager =
        appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    @Volatile
    private var scoStarted = false

    @Volatile
    private var communicationDeviceSet = false

    fun routeToBluetoothIfAvailable() {
        try {
            @Suppress("DEPRECATION")
            if (audioManager.isBluetoothA2dpOn) {
                return
            }

            // Fallback: use MediaRouter to select Bluetooth A2DP route
            val mediaRouter =
                appContext.getSystemService(Context.MEDIA_ROUTER_SERVICE) as? MediaRouter
            if (mediaRouter != null) {
                for (i in 0 until mediaRouter.routeCount) {
                    val route = mediaRouter.getRouteAt(i)
                    if (route.deviceType == MediaRouter.RouteInfo.DEVICE_TYPE_BLUETOOTH) {
                        mediaRouter.selectRoute(MediaRouter.ROUTE_TYPE_LIVE_AUDIO, route)
                        break
                    }
                }
            }
        } catch (_: Exception) {
            // Ignore routing errors on devices with restricted audio permissions/states
        }
    }

    fun restoreNormalRouting() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (communicationDeviceSet) {
                    audioManager.clearCommunicationDevice()
                    communicationDeviceSet = false
                }
            } else {
                if (scoStarted) {
                    @Suppress("DEPRECATION")
                    audioManager.isBluetoothScoOn = false
                    @Suppress("DEPRECATION")
                    audioManager.stopBluetoothSco()
                    scoStarted = false
                }
            }
        } catch (_: Exception) {
        }
    }
}
