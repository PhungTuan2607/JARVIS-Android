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

    /**
     * Activates phone-call style Bluetooth SCO communication routing.
     * ONLY used for real phone calls (placeCall).
     */
    fun routeForCall() {
        activateScoOrCommunicationDevice("placeCall")
    }

    /**
     * Activates Bluetooth SCO audio routing specifically during voice input (STT Listening phase).
     * Ensures the Bluetooth headset microphone is used for input instead of the phone mic.
     */
    fun routeForVoiceInput() {
        activateScoOrCommunicationDevice("routeForVoiceInput")
    }

    private fun activateScoOrCommunicationDevice(reason: String) {
        try {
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
                    Log.i(TAG, "$reason: setCommunicationDevice (${headsetDevice.productName}, type=${headsetDevice.type}) success=$success")
                } else {
                    Log.d(TAG, "$reason: No Bluetooth SCO/BLE/wired headset found in availableCommunicationDevices")
                }
            } else {
                @Suppress("DEPRECATION")
                if (audioManager.isBluetoothScoAvailableOffCall) {
                    audioManager.startBluetoothSco()
                    audioManager.isBluetoothScoOn = true
                    Log.i(TAG, "$reason: Bluetooth SCO started (API < 31)")
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "$reason: Failed to activate SCO/communication device: ${e.message}")
        }
    }

    /**
     * Returns true if Bluetooth SCO (or BLE headset communication device on API 31+) is currently active.
     */
    fun isScoActuallyActive(): Boolean {
        return try {
            @Suppress("DEPRECATION")
            val legacyScoOn = audioManager.isBluetoothScoOn
            val commType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                audioManager.communicationDevice?.type
            } else {
                null
            }
            legacyScoOn ||
                commType == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                commType == AudioDeviceInfo.TYPE_BLE_HEADSET
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Restores normal audio routing (clears communication device, stops SCO, resets audio mode to MODE_NORMAL).
     */
    fun restoreNormalRouting() {
        try {
            val hadCommDevice = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                audioManager.communicationDevice != null
            } else {
                false
            }
            @Suppress("DEPRECATION")
            val hadLegacySco = audioManager.isBluetoothScoOn
            val hadNonNormalMode = audioManager.mode != AudioManager.MODE_NORMAL

            if (!hadCommDevice && !hadLegacySco && !hadNonNormalMode) {
                return
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && hadCommDevice) {
                audioManager.clearCommunicationDevice()
                Log.i(TAG, "Communication device cleared")
            }
            if (hadLegacySco) {
                @Suppress("DEPRECATION")
                audioManager.isBluetoothScoOn = false
                @Suppress("DEPRECATION")
                audioManager.stopBluetoothSco()
                Log.i(TAG, "Bluetooth SCO stopped")
            }

            if (hadNonNormalMode) {
                audioManager.mode = AudioManager.MODE_NORMAL
            }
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
