package com.jarvis.mobile.voice.audio

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.util.Log

/**
 * Manages phone-call / VoIP style audio routing (MODE_IN_COMMUNICATION + Bluetooth SCO)
 * for Bluetooth headsets (AirPods, Galaxy Buds, etc.) and wired headsets.
 * This guarantees the Bluetooth headset microphone is used for input (voice calls & JARVIS interaction)
 * without aggressive far-field noise suppression cutting off the user's voice.
 */
class BluetoothAudioRouter(context: Context) {

    companion object {
        private const val TAG = "BluetoothAudioRouter"
    }

    private val appContext = context.applicationContext
    private val audioManager =
        appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    @Volatile
    private var scoStarted = false

    @Volatile
    private var communicationDeviceSet = false

    /**
     * Activates phone-call style Bluetooth SCO communication routing for both Mic input and Audio output.
     */
    fun startBluetoothRouting() {
        try {
            // Set audio mode to MODE_IN_COMMUNICATION (telephony/VoIP call mode)
            audioManager.mode = AudioManager.MODE_IN_COMMUNICATION

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val availableDevices = audioManager.availableCommunicationDevices
                val headsetDevice = availableDevices.firstOrNull { device ->
                    device.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                            device.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                            device.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                            device.type == AudioDeviceInfo.TYPE_USB_HEADSET
                }

                if (headsetDevice != null) {
                    val success = audioManager.setCommunicationDevice(headsetDevice)
                    communicationDeviceSet = success
                    Log.i(TAG, "Telephony voice call routing enabled via setCommunicationDevice (${headsetDevice.productName}, type=${headsetDevice.type}) success=$success")
                } else {
                    Log.d(TAG, "No Bluetooth SCO/BLE or Wired headset found in availableCommunicationDevices, using MODE_IN_COMMUNICATION fallback")
                }
            } else {
                @Suppress("DEPRECATION")
                if (audioManager.isBluetoothScoAvailableOffCall) {
                    audioManager.startBluetoothSco()
                    audioManager.isBluetoothScoOn = true
                    scoStarted = true
                    Log.i(TAG, "Bluetooth SCO started in MODE_IN_COMMUNICATION (API < 31)")
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to start phone-call bluetooth audio routing: ${e.message}")
        }
    }

    /**
     * Legacy method alias for backward compatibility.
     */
    fun routeToBluetoothIfAvailable() {
        startBluetoothRouting()
    }

    /**
     * Restores normal audio routing (clears communication device, stops SCO, resets audio mode to MODE_NORMAL).
     */
    fun restoreNormalRouting() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (communicationDeviceSet) {
                    audioManager.clearCommunicationDevice()
                    communicationDeviceSet = false
                    Log.i(TAG, "Communication device cleared")
                }
            }
            if (scoStarted) {
                @Suppress("DEPRECATION")
                audioManager.isBluetoothScoOn = false
                @Suppress("DEPRECATION")
                audioManager.stopBluetoothSco()
                scoStarted = false
                Log.i(TAG, "Bluetooth SCO stopped")
            }
            audioManager.mode = AudioManager.MODE_NORMAL
        } catch (e: Exception) {
            Log.w(TAG, "Failed to restore normal audio routing: ${e.message}")
        }
    }

    /**
     * Returns true if a headset (Bluetooth SCO/BLE, Wired, or USB) is connected and available.
     */
    fun isHeadsetConnected(): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                audioManager.availableCommunicationDevices.any { device ->
                    device.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                            device.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                            device.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                            device.type == AudioDeviceInfo.TYPE_USB_HEADSET
                }
            } else {
                val devices = audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS)
                devices.any { device ->
                    device.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                            device.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                            device.type == AudioDeviceInfo.TYPE_USB_HEADSET
                }
            }
        } catch (e: Exception) {
            false
        }
    }
}
