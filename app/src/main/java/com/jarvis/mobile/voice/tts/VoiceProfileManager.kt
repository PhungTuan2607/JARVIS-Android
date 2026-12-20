package com.jarvis.mobile.voice.tts

import android.content.Context
import android.util.Log
import com.jarvis.mobile.data.local.entity.VoiceProfileEntity

/**
 * Voice Profile & Environmental Adaptive TTS Volume Manager (Section 3.6 of JARVIS_PROJECT.md).
 * Manages preset voice profiles (Butler, Night Mode, Alert) and adapts stream volume dynamically
 * based on ambient room noise floor (RMS).
 */
class VoiceProfileManager(
    val context: Context? = null
) {

    companion object {
        private const val TAG = "VoiceProfileManager"

        val BUTLER_MALE = VoiceProfileEntity(
            id = "butler_male",
            name = "Quản gia nam trầm",
            speed = 1.0f,
            pitch = 0.92f,
            isDefault = true
        )

        val NIGHT_MODE = VoiceProfileEntity(
            id = "night_mode",
            name = "Ban đêm nhỏ nhẹ",
            speed = 0.85f,
            pitch = 0.88f,
            isDefault = false
        )

        val ALERT_MODE = VoiceProfileEntity(
            id = "alert_mode",
            name = "Cảnh báo rõ ràng",
            speed = 1.15f,
            pitch = 1.0f,
            isDefault = false
        )

        fun getAvailableProfiles(): List<VoiceProfileEntity> = listOf(BUTLER_MALE, NIGHT_MODE, ALERT_MODE)
    }

    private fun safeLog(msg: String) {
        runCatching { Log.i(TAG, msg) }
    }

    /**
     * Dynamically calculates TTS volume scale (0.0..1.0) based on ambient noise floor RMS and current hour.
     */
    fun adaptVolumeToNoiseFloor(ambientNoiseRms: Double, currentHour: Int): Float {
        val targetRatio = when {
            // Night time (22:00 - 06:00) or quiet room (< 80 RMS) -> Soft volume (~40%)
            currentHour >= 22 || currentHour < 6 || ambientNoiseRms < 80.0 -> 0.40f
            // Noisy room (> 600 RMS) -> Boost volume (~85%)
            ambientNoiseRms > 600.0 -> 0.85f
            // Normal environment -> Medium volume (~70%)
            else -> 0.70f
        }
        safeLog("Calculated adaptive TTS volume ratio $targetRatio (noiseFloorRms=${"%.0f".format(ambientNoiseRms)}, hour=$currentHour)")
        return targetRatio
    }
}
