package com.jarvis.mobile.data.repository

import android.content.Context
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.jarvis.mobile.work.CleanupWorker
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.jarvis.mobile.domain.model.VoiceSettings
import com.jarvis.mobile.domain.model.WakeSettings
import com.jarvis.mobile.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "jarvis_settings")

class SettingsRepositoryImpl(private val context: Context) : SettingsRepository {

    companion object {
        private val WAKE_ENABLED = booleanPreferencesKey("wake_enabled")
        private val WAKE_BACKGROUND = booleanPreferencesKey("wake_background")
        private val WAKE_OWNER_ONLY = booleanPreferencesKey("wake_owner_only")
        private val WAKE_LIVE_MODE = booleanPreferencesKey("wake_live_mode")
        private val WAKE_SENSITIVITY = floatPreferencesKey("wake_sensitivity")
        private val WAKE_CLAP = booleanPreferencesKey("wake_clap")
        private val WAKE_HEADSET = booleanPreferencesKey("wake_headset")

        private val VOICE_SPEAK = booleanPreferencesKey("voice_speak")
        private val VOICE_VOLUME = floatPreferencesKey("voice_volume")
        private val VOICE_RATE = floatPreferencesKey("voice_rate")
        private val VOICE_PITCH = floatPreferencesKey("voice_pitch")
        private val VOICE_ID = stringPreferencesKey("voice_id")
        private val USE_LOCAL_FALLBACK = booleanPreferencesKey("use_local_fallback")
        private val ALLOWED_APPS = stringPreferencesKey("allowed_notification_apps")
        private val QUIET_HOURS_START = intPreferencesKey("quiet_hours_start")
        private val QUIET_HOURS_END = intPreferencesKey("quiet_hours_end")
        private val CALENDAR_TRIGGERS_ENABLED = booleanPreferencesKey("calendar_triggers_enabled")
        private val HEALTH_CONNECT_ENABLED = booleanPreferencesKey("health_connect_enabled")

        private val DEFAULT_ALLOWED_APPS = setOf(
            "com.zing.zalo",
            "com.facebook.orca",
            "org.telegram.messenger",
            "com.whatsapp",
            "com.vcb",
            "com.vietcombank",
            "com.mbmobile",
            "com.techcombank",
            "com.google.android.apps.messaging",
            "com.android.mms",
            "com.google.android.calendar",
            "com.android.calendar"
        )
    }

    override val wakeSettingsFlow: Flow<WakeSettings> = context.dataStore.data.map { prefs ->
        WakeSettings(
            enabled = prefs[WAKE_ENABLED] ?: true,
            background = prefs[WAKE_BACKGROUND] ?: true,
            ownerOnly = prefs[WAKE_OWNER_ONLY] ?: true,
            liveMode = prefs[WAKE_LIVE_MODE] ?: false,
            sensitivity = prefs[WAKE_SENSITIVITY] ?: 0.55f,
            clap = prefs[WAKE_CLAP] ?: true,
            headsetButton = prefs[WAKE_HEADSET] ?: false
        )
    }

    override val voiceSettingsFlow: Flow<VoiceSettings> = context.dataStore.data.map { prefs ->
        VoiceSettings(
            speak = prefs[VOICE_SPEAK] ?: true,
            volume = prefs[VOICE_VOLUME] ?: 0.7f,
            rate = prefs[VOICE_RATE] ?: 1.0f,
            pitch = prefs[VOICE_PITCH] ?: 1.0f,
            voiceId = prefs[VOICE_ID] ?: ""
        )
    }

    override val useLocalFallbackFlow: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[USE_LOCAL_FALLBACK] ?: true
    }

    override suspend fun isLocalFallbackEnabled(): Boolean = useLocalFallbackFlow.first()

    override suspend fun saveUseLocalFallback(enabled: Boolean) {
        context.dataStore.edit { prefs -> prefs[USE_LOCAL_FALLBACK] = enabled }
    }

    override suspend fun saveWakeSettings(settings: WakeSettings) {
        context.dataStore.edit { prefs ->
            prefs[WAKE_ENABLED] = settings.enabled
            prefs[WAKE_BACKGROUND] = settings.background
            prefs[WAKE_OWNER_ONLY] = settings.ownerOnly
            prefs[WAKE_LIVE_MODE] = settings.liveMode
            prefs[WAKE_SENSITIVITY] = settings.sensitivity
            prefs[WAKE_CLAP] = settings.clap
            prefs[WAKE_HEADSET] = settings.headsetButton
        }
    }

    override suspend fun saveVoiceSettings(settings: VoiceSettings) {
        context.dataStore.edit { prefs ->
            prefs[VOICE_SPEAK] = settings.speak
            prefs[VOICE_VOLUME] = settings.volume
            prefs[VOICE_RATE] = settings.rate
            prefs[VOICE_PITCH] = settings.pitch
            prefs[VOICE_ID] = settings.voiceId
        }
    }

    override val allowedAppsFlow: Flow<Set<String>> = context.dataStore.data.map { prefs ->
        val raw = prefs[ALLOWED_APPS]
        if (raw == null) {
            DEFAULT_ALLOWED_APPS
        } else if (raw.isBlank()) {
            emptySet()
        } else {
            raw.split(",").map { it.trim() }.filter { it.isNotBlank() }.toSet()
        }
    }

    override suspend fun getAllowedApps(): Set<String> = allowedAppsFlow.first()

    override suspend fun setAllowedApps(apps: Set<String>) {
        context.dataStore.edit { prefs ->
            prefs[ALLOWED_APPS] = apps.joinToString(",")
        }
    }

    override val quietHoursFlow: Flow<Pair<Int, Int>> = context.dataStore.data.map { prefs ->
        Pair(prefs[QUIET_HOURS_START] ?: 22, prefs[QUIET_HOURS_END] ?: 7)
    }

    override suspend fun getQuietHours(): Pair<Int, Int> = quietHoursFlow.first()

    override suspend fun saveQuietHours(startHour: Int, endHour: Int) {
        context.dataStore.edit { prefs ->
            prefs[QUIET_HOURS_START] = startHour
            prefs[QUIET_HOURS_END] = endHour
        }
    }

    override val calendarTriggersEnabledFlow: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[CALENDAR_TRIGGERS_ENABLED] ?: true
    }

    override suspend fun isCalendarTriggersEnabled(): Boolean = calendarTriggersEnabledFlow.first()

    override suspend fun saveCalendarTriggersEnabled(enabled: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[CALENDAR_TRIGGERS_ENABLED] = enabled
        }
    }

    override val healthConnectEnabledFlow: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[HEALTH_CONNECT_ENABLED] ?: false
    }

    override suspend fun isHealthConnectEnabled(): Boolean = healthConnectEnabledFlow.first()

    override suspend fun saveHealthConnectEnabled(enabled: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[HEALTH_CONNECT_ENABLED] = enabled
        }
    }

    override suspend fun runCleanupNow(context: Context) {
        WorkManager.getInstance(context).beginUniqueWork(
            "cleanup_now",
            ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<CleanupWorker>().build()
        ).enqueue()
    }
}
