package com.jarvis.mobile.domain.repository

import com.jarvis.mobile.domain.model.VoiceSettings
import com.jarvis.mobile.domain.model.WakeSettings
import kotlinx.coroutines.flow.Flow

interface SettingsRepository {
    val wakeSettingsFlow: Flow<WakeSettings>
    val voiceSettingsFlow: Flow<VoiceSettings>
    val useLocalFallbackFlow: Flow<Boolean>
    suspend fun isLocalFallbackEnabled(): Boolean
    suspend fun saveUseLocalFallback(enabled: Boolean)
    suspend fun saveWakeSettings(settings: WakeSettings)
    suspend fun saveVoiceSettings(settings: VoiceSettings)
}
