package com.jarvis.mobile.data.repository

import android.content.Context
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.jarvis.mobile.work.CleanupWorker
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.SharedPreferencesMigration
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.jarvis.mobile.domain.model.SttEngineType
import com.jarvis.mobile.domain.model.VoiceSettings
import com.jarvis.mobile.domain.model.WakeSettings
import com.jarvis.mobile.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private const val LEGACY_DEBUG_PREFS = "jarvis_debug_prefs"

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(
    name = "jarvis_settings",
    produceMigrations = { context ->
        listOf(
            SharedPreferencesMigration(
                context = context,
                sharedPreferencesName = LEGACY_DEBUG_PREFS,
                keysToMigrate = setOf("wake_enabled", "is_user_muted", "kws_threshold")
            )
        )
    }
)

class SettingsRepositoryImpl(private val context: Context) : SettingsRepository {

    companion object {
        private val WAKE_ENABLED = booleanPreferencesKey("wake_enabled")
        private val WAKE_BACKGROUND = booleanPreferencesKey("wake_background")
        private val WAKE_OWNER_ONLY = booleanPreferencesKey("wake_owner_only")
        private val WAKE_LIVE_MODE = booleanPreferencesKey("wake_live_mode")
        private val WAKE_SENSITIVITY = floatPreferencesKey("wake_sensitivity")
        private val WAKE_HEADSET = booleanPreferencesKey("wake_headset")
        private val ALWAYS_ON_BACKGROUND = booleanPreferencesKey("always_on_background")
        private val IS_USER_MUTED = booleanPreferencesKey("is_user_muted")
        private val GUEST_MODE_ENABLED = booleanPreferencesKey("guest_mode_enabled")
        private val HAPTIC_FEEDBACK_ENABLED = booleanPreferencesKey("haptic_feedback_enabled")
        private val SOUND_FEEDBACK_ENABLED = booleanPreferencesKey("sound_feedback_enabled")
        private val APP_LANGUAGE = stringPreferencesKey("app_language")
        private val STT_ENGINE = stringPreferencesKey("stt_engine")
        private val KWS_THRESHOLD = floatPreferencesKey("kws_threshold")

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
        private val AUTOMATION_CONFIRMATION_ENABLED = booleanPreferencesKey("automation_confirmation_enabled")
        private val AUTOMATION_MAX_STEPS = intPreferencesKey("automation_max_steps")
        private val BRIEFING_LAST_MORNING_DATE = stringPreferencesKey("briefing_last_morning_date")
        private val BRIEFING_LAST_EVENING_DATE = stringPreferencesKey("briefing_last_evening_date")
        private val BRIEFING_SUPPRESSED_DATE = stringPreferencesKey("briefing_suppressed_date")
        private val WEATHER_CACHE_TEMP_C = doublePreferencesKey("weather_cache_temp_c")
        private val WEATHER_CACHE_SUMMARY = stringPreferencesKey("weather_cache_summary")
        private val WEATHER_CACHE_UPDATED_AT = longPreferencesKey("weather_cache_updated_at")

        private val DEFAULT_ALLOWED_APPS = setOf(
            "com.zing.zalo",
            "com.facebook.orca",
            "com.facebook.katana",
            "org.telegram.messenger",
            "com.whatsapp",
            "com.vcb",
            "com.vietcombank",
            "com.mbmobile",
            "com.mb.mobile",
            "com.techcombank",
            "vn.com.techcombank",
            "com.agribank.mobilebanking",
            "com.msb.psb",
            "com.vnpay",
            "com.momo",
            "com.zalopay",
            "com.google.android.apps.messaging",
            "com.android.mms",
            "com.samsung.android.messaging",
            "com.google.android.calendar",
            "com.android.calendar",
            "com.google.android.gm",
            "com.android.shell"
        )
    }

    override val wakeSettingsFlow: Flow<WakeSettings> = context.dataStore.data.map { prefs ->
        WakeSettings(
            enabled = prefs[WAKE_ENABLED] ?: false,
            background = prefs[WAKE_BACKGROUND] ?: false,
            ownerOnly = prefs[WAKE_OWNER_ONLY] ?: true,
            liveMode = prefs[WAKE_LIVE_MODE] ?: false,
            sensitivity = prefs[WAKE_SENSITIVITY] ?: 0.55f,
            headsetButton = prefs[WAKE_HEADSET] ?: false,
            alwaysOnBackground = prefs[ALWAYS_ON_BACKGROUND] ?: false,
            guestModeEnabled = prefs[GUEST_MODE_ENABLED] ?: false
        )
    }

    override val isUserMutedFlow: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[IS_USER_MUTED] ?: false
    }

    override val automationConfirmationEnabledFlow: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[AUTOMATION_CONFIRMATION_ENABLED] ?: true
    }

    override suspend fun isAutomationConfirmationEnabled(): Boolean = automationConfirmationEnabledFlow.first()

    override suspend fun saveAutomationConfirmationEnabled(enabled: Boolean) {
        context.dataStore.edit { prefs -> prefs[AUTOMATION_CONFIRMATION_ENABLED] = enabled }
    }

    override val automationMaxStepsFlow: Flow<Int> = context.dataStore.data.map { prefs ->
        prefs[AUTOMATION_MAX_STEPS] ?: 20
    }

    override suspend fun getAutomationMaxSteps(): Int = automationMaxStepsFlow.first()

    override suspend fun saveAutomationMaxSteps(maxSteps: Int) {
        val clamped = maxSteps.coerceIn(5, 30)
        context.dataStore.edit { prefs -> prefs[AUTOMATION_MAX_STEPS] = clamped }
    }

    override val alwaysOnBackgroundFlow: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[ALWAYS_ON_BACKGROUND] ?: false
    }

    override val hapticFeedbackEnabledFlow: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[HAPTIC_FEEDBACK_ENABLED] ?: true
    }

    override val soundFeedbackEnabledFlow: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[SOUND_FEEDBACK_ENABLED] ?: false
    }

    override val guestModeEnabledFlow: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[GUEST_MODE_ENABLED] ?: false
    }

    override val languageFlow: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[APP_LANGUAGE] ?: "vi"
    }

    override val sttEngineFlow: Flow<SttEngineType> = context.dataStore.data.map { prefs ->
        val raw = prefs[STT_ENGINE]
        if (raw != null) {
            runCatching { SttEngineType.valueOf(raw) }.getOrDefault(SttEngineType.AUTO)
        } else {
            SttEngineType.AUTO
        }
    }

    override suspend fun getSttEngine(): SttEngineType = sttEngineFlow.first()

    override suspend fun saveSttEngine(engine: SttEngineType) {
        context.dataStore.edit { prefs ->
            prefs[STT_ENGINE] = engine.name
        }
    }

    override suspend fun getLanguage(): String = languageFlow.first()

    override suspend fun saveLanguage(lang: String) {
        context.dataStore.edit { prefs ->
            prefs[APP_LANGUAGE] = lang
        }
    }

    override suspend fun isHapticFeedbackEnabled(): Boolean = hapticFeedbackEnabledFlow.first()

    override suspend fun saveHapticFeedbackEnabled(enabled: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[HAPTIC_FEEDBACK_ENABLED] = enabled
        }
    }

    override suspend fun isSoundFeedbackEnabled(): Boolean = soundFeedbackEnabledFlow.first()

    override suspend fun saveSoundFeedbackEnabled(enabled: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[SOUND_FEEDBACK_ENABLED] = enabled
        }
    }

    override suspend fun isGuestModeEnabled(): Boolean = guestModeEnabledFlow.first()

    override suspend fun saveGuestModeEnabled(enabled: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[GUEST_MODE_ENABLED] = enabled
        }
    }

    override suspend fun isWakeEnabled(): Boolean = wakeSettingsFlow.first().enabled

    override suspend fun saveWakeEnabled(enabled: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[WAKE_ENABLED] = enabled
        }
    }

    override suspend fun isUserMuted(): Boolean = isUserMutedFlow.first()

    override suspend fun saveUserMuted(muted: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[IS_USER_MUTED] = muted
        }
    }

    override suspend fun isAlwaysOnBackground(): Boolean = alwaysOnBackgroundFlow.first()

    override suspend fun saveAlwaysOnBackground(enabled: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[ALWAYS_ON_BACKGROUND] = enabled
        }
    }

    suspend fun getKwsThreshold(defaultValue: Float = 0.3f): Float =
        context.dataStore.data.first()[KWS_THRESHOLD] ?: defaultValue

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
            prefs[WAKE_HEADSET] = settings.headsetButton
            prefs[ALWAYS_ON_BACKGROUND] = settings.alwaysOnBackground
            prefs[GUEST_MODE_ENABLED] = settings.guestModeEnabled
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

    override suspend fun getLastBriefingDate(type: String): String? {
        val key = if (type.equals("EVENING", ignoreCase = true)) {
            BRIEFING_LAST_EVENING_DATE
        } else {
            BRIEFING_LAST_MORNING_DATE
        }
        return context.dataStore.data.first()[key]
    }

    override suspend fun saveLastBriefingDate(type: String, dateIso: String) {
        val key = if (type.equals("EVENING", ignoreCase = true)) {
            BRIEFING_LAST_EVENING_DATE
        } else {
            BRIEFING_LAST_MORNING_DATE
        }
        context.dataStore.edit { prefs ->
            prefs[key] = dateIso
        }
    }

    override suspend fun getBriefingSuppressedDate(): String? =
        context.dataStore.data.first()[BRIEFING_SUPPRESSED_DATE]

    override suspend fun saveBriefingSuppressedDate(dateIso: String) {
        context.dataStore.edit { prefs ->
            prefs[BRIEFING_SUPPRESSED_DATE] = dateIso
        }
    }

    override suspend fun getWeatherCache(): Triple<Double, String, Long>? {
        val prefs = context.dataStore.data.first()
        val temp = prefs[WEATHER_CACHE_TEMP_C] ?: return null
        val summary = prefs[WEATHER_CACHE_SUMMARY].orEmpty()
        val updatedAt = prefs[WEATHER_CACHE_UPDATED_AT] ?: return null
        return Triple(temp, summary, updatedAt)
    }

    override suspend fun saveWeatherCache(tempC: Double, summary: String, updatedAtMillis: Long) {
        context.dataStore.edit { prefs ->
            prefs[WEATHER_CACHE_TEMP_C] = tempC
            prefs[WEATHER_CACHE_SUMMARY] = summary
            prefs[WEATHER_CACHE_UPDATED_AT] = updatedAtMillis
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
