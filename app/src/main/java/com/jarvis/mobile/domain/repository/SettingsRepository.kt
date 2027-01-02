package com.jarvis.mobile.domain.repository

import android.content.Context
import com.jarvis.mobile.domain.model.SttEngineType
import com.jarvis.mobile.domain.model.VoiceSettings
import com.jarvis.mobile.domain.model.WakeSettings
import kotlinx.coroutines.flow.Flow

interface SettingsRepository {
    val wakeSettingsFlow: Flow<WakeSettings>
    val voiceSettingsFlow: Flow<VoiceSettings>
    val useLocalFallbackFlow: Flow<Boolean>
    val allowedAppsFlow: Flow<Set<String>>
    val quietHoursFlow: Flow<Pair<Int, Int>>
    val calendarTriggersEnabledFlow: Flow<Boolean>
    val healthConnectEnabledFlow: Flow<Boolean>
    val isUserMutedFlow: Flow<Boolean>
    val alwaysOnBackgroundFlow: Flow<Boolean>
    val automationConfirmationEnabledFlow: Flow<Boolean>
    val automationMaxStepsFlow: Flow<Int>
    val hapticFeedbackEnabledFlow: Flow<Boolean>
    val soundFeedbackEnabledFlow: Flow<Boolean>
    val guestModeEnabledFlow: Flow<Boolean>
    val languageFlow: Flow<String>
    val sttEngineFlow: Flow<SttEngineType>
    suspend fun getSttEngine(): SttEngineType
    suspend fun saveSttEngine(engine: SttEngineType)
    suspend fun getLanguage(): String
    suspend fun saveLanguage(lang: String)
    suspend fun isWakeEnabled(): Boolean
    suspend fun saveWakeEnabled(enabled: Boolean)
    suspend fun isUserMuted(): Boolean
    suspend fun saveUserMuted(muted: Boolean)
    suspend fun isAlwaysOnBackground(): Boolean
    suspend fun saveAlwaysOnBackground(enabled: Boolean)
    suspend fun isAutomationConfirmationEnabled(): Boolean
    suspend fun saveAutomationConfirmationEnabled(enabled: Boolean)
    suspend fun getAutomationMaxSteps(): Int
    suspend fun saveAutomationMaxSteps(maxSteps: Int)
    suspend fun isHapticFeedbackEnabled(): Boolean
    suspend fun saveHapticFeedbackEnabled(enabled: Boolean)
    suspend fun isSoundFeedbackEnabled(): Boolean
    suspend fun saveSoundFeedbackEnabled(enabled: Boolean)
    suspend fun isGuestModeEnabled(): Boolean
    suspend fun saveGuestModeEnabled(enabled: Boolean)
    suspend fun isLocalFallbackEnabled(): Boolean
    suspend fun saveUseLocalFallback(enabled: Boolean)
    suspend fun saveWakeSettings(settings: WakeSettings)
    suspend fun saveVoiceSettings(settings: VoiceSettings)
    suspend fun getAllowedApps(): Set<String>
    suspend fun setAllowedApps(apps: Set<String>)
    suspend fun getQuietHours(): Pair<Int, Int>
    suspend fun saveQuietHours(startHour: Int, endHour: Int)
    suspend fun isCalendarTriggersEnabled(): Boolean
    suspend fun saveCalendarTriggersEnabled(enabled: Boolean)
    suspend fun isHealthConnectEnabled(): Boolean
    suspend fun saveHealthConnectEnabled(enabled: Boolean)
    suspend fun getLastBriefingDate(type: String): String? = null
    suspend fun saveLastBriefingDate(type: String, dateIso: String) {}
    suspend fun getBriefingSuppressedDate(): String? = null
    suspend fun saveBriefingSuppressedDate(dateIso: String) {}
    suspend fun getWeatherCache(): Triple<Double, String, Long>? = null
    suspend fun saveWeatherCache(tempC: Double, summary: String, updatedAtMillis: Long) {}
    suspend fun runCleanupNow(context: Context)
}
