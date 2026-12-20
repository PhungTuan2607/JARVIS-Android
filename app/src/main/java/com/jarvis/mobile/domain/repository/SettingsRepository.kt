package com.jarvis.mobile.domain.repository

import android.content.Context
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
    suspend fun runCleanupNow(context: Context)
}
