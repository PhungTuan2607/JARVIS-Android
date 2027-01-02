package com.jarvis.mobile.security

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.util.Log
import java.util.Locale

/**
 * Checks whether a trusted personal Bluetooth audio device is currently connected.
 * Supports user-configurable toggle and device list stored in SharedPreferences,
 * defaulting to Buds3 Pro if not yet customized.
 */
object TrustedBluetoothHelper {
    private const val TAG = "TrustedBluetooth"
    private const val PREFS_NAME = "jarvis_trusted_bluetooth"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_DEVICE_NAMES = "trusted_device_names"
    private val DEFAULT_TRUSTED_KEYWORDS = listOf("buds3 pro", "buds 3 pro", "galaxy buds3 pro")

    fun isEnabled(context: Context): Boolean {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_ENABLED, true)
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ENABLED, enabled)
            .apply()
    }

    fun getTrustedNames(context: Context): Set<String> {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val saved = prefs.getStringSet(KEY_DEVICE_NAMES, null)
        return if (saved.isNullOrEmpty()) DEFAULT_TRUSTED_KEYWORDS.toSet() else saved
    }

    fun setTrustedNames(context: Context, names: Set<String>) {
        val cleaned = names.map { it.trim().lowercase(Locale.ROOT) }.filter { it.isNotEmpty() }.toSet()
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putStringSet(KEY_DEVICE_NAMES, cleaned)
            .apply()
    }

    fun addTrustedDevice(context: Context, deviceName: String) {
        val normalized = deviceName.trim().lowercase(Locale.ROOT)
        if (normalized.isEmpty()) return
        val current = getTrustedNames(context).toMutableSet()
        current.add(normalized)
        setTrustedNames(context, current)
    }

    fun removeTrustedDevice(context: Context, deviceName: String) {
        val normalized = deviceName.trim().lowercase(Locale.ROOT)
        val current = getTrustedNames(context).toMutableSet()
        current.remove(normalized)
        setTrustedNames(context, current)
    }

    fun getConnectedBluetoothDeviceNames(context: Context): List<String> {
        return try {
            val audioManager = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val candidates = mutableListOf<AudioDeviceInfo>()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                candidates.addAll(audioManager.availableCommunicationDevices)
            }
            candidates.addAll(audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS))

            candidates.filter { device ->
                device.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                    device.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                    device.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                    device.type == AudioDeviceInfo.TYPE_BLE_SPEAKER
            }
                .mapNotNull { it.productName?.toString()?.trim()?.takeIf { n -> n.isNotEmpty() } }
                .distinctBy { it.lowercase(Locale.ROOT) }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to list Bluetooth audio devices: ${e.message}")
            emptyList()
        }
    }

    fun getConnectedTrustedDeviceName(
        context: Context,
        trustedKeywords: List<String>? = null
    ): String? {
        if (!isEnabled(context)) return null
        return try {
            val targets = (trustedKeywords ?: getTrustedNames(context).toList())
                .map { it.trim().lowercase(Locale.ROOT) }
                .filter { it.isNotEmpty() }
            if (targets.isEmpty()) return null

            val connected = getConnectedBluetoothDeviceNames(context)
            val match = connected.firstOrNull { name ->
                val lower = name.lowercase(Locale.ROOT)
                targets.any { key -> lower == key || lower.contains(key) }
            }

            match?.also {
                Log.i(TAG, "Trusted Bluetooth device active: $it")
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to query trusted Bluetooth devices: ${e.message}")
            null
        }
    }
}
