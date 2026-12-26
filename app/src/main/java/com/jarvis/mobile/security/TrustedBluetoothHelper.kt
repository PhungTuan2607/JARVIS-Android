package com.jarvis.mobile.security

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.util.Log
import java.util.Locale

/**
 * Checks whether a trusted personal Bluetooth audio device (default: Buds3 Pro)
 * is currently connected. Used for hands-free Owner session trust.
 */
object TrustedBluetoothHelper {
    private const val TAG = "TrustedBluetooth"
    private val DEFAULT_TRUSTED_KEYWORDS = listOf("buds3 pro", "buds 3 pro", "galaxy buds3 pro")

    fun getConnectedTrustedDeviceName(
        context: Context,
        trustedKeywords: List<String> = DEFAULT_TRUSTED_KEYWORDS
    ): String? {
        return try {
            val audioManager = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val normalizedTargets = trustedKeywords.map { it.trim().lowercase(Locale.ROOT) }.filter { it.isNotEmpty() }

            val candidates = mutableListOf<AudioDeviceInfo>()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                candidates.addAll(audioManager.availableCommunicationDevices)
            }
            candidates.addAll(audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS))

            val match = candidates.firstOrNull { device ->
                val isBt = device.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                    device.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                    device.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                    device.type == AudioDeviceInfo.TYPE_BLE_SPEAKER
                if (!isBt) return@firstOrNull false
                val name = device.productName?.toString()?.trim()?.lowercase(Locale.ROOT).orEmpty()
                name.isNotEmpty() && normalizedTargets.any { key -> name.contains(key) }
            }

            match?.productName?.toString()?.trim()?.also {
                Log.i(TAG, "Trusted Bluetooth device active: $it")
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to query trusted Bluetooth devices: ${e.message}")
            null
        }
    }
}
