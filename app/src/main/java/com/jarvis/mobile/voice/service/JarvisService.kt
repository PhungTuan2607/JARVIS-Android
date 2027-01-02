package com.jarvis.mobile.voice.service

import android.Manifest
import android.R
import android.annotation.SuppressLint
import android.app.ActivityManager
import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.ComponentName
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import com.jarvis.mobile.receiver.BluetoothReceiver
import android.net.ConnectivityManager
import android.net.Network
import android.media.AudioManager
import android.media.ToneGenerator
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Binder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import android.util.Log
import android.view.KeyEvent
import java.util.Locale
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.media.session.MediaButtonReceiver
import com.jarvis.mobile.BuildConfig
import com.jarvis.mobile.MainActivity
import com.jarvis.mobile.domain.notification.NotificationCategory
import com.jarvis.mobile.overlay.WakeOverlayManager
import com.jarvis.mobile.service.JarvisNotificationListener
import com.jarvis.mobile.voice.persona.PersonaChannel
import com.jarvis.mobile.voice.persona.PersonaContext
import com.jarvis.mobile.voice.persona.PersonaPrompts
import com.jarvis.mobile.voice.persona.VoicePersona
import com.jarvis.mobile.core.navigation.LauncherIntentFactory
import com.jarvis.mobile.brain.LocalBrain
import com.jarvis.mobile.domain.search.ResearchOrchestrator
import com.jarvis.mobile.receiver.BatteryReceiver
import com.jarvis.mobile.data.local.JarvisDatabase
import com.jarvis.mobile.engine.ProactiveEventEngine
import com.jarvis.mobile.data.local.SpeakersDatabase
import com.jarvis.mobile.data.security.DatabaseCorruptedException
import com.jarvis.mobile.data.local.entity.LogEntity
import com.jarvis.mobile.data.repository.ChatRepositoryImpl
import com.jarvis.mobile.data.repository.MemoryRepositoryImpl
import com.jarvis.mobile.data.repository.SettingsRepositoryImpl
import com.jarvis.mobile.data.repository.UsageRepositoryImpl
import com.jarvis.mobile.data.security.SpeakerCipher
import com.jarvis.mobile.domain.brain.Brain
import com.jarvis.mobile.domain.model.ChatMessage
import com.jarvis.mobile.domain.model.SttEngineType
import com.jarvis.mobile.domain.model.UserInput
import com.jarvis.mobile.domain.repository.ChatRepository
import com.jarvis.mobile.domain.repository.SettingsRepository
import com.jarvis.mobile.policy.PolicyEngine
import com.jarvis.mobile.tools.ToolExecutor
import com.jarvis.mobile.core.telemetry.LatencyTracer
import com.jarvis.mobile.voice.audio.AudioFocusManager
import com.jarvis.mobile.voice.audio.AudioPipeline
import com.jarvis.mobile.voice.audio.AudioRouteManager
import com.jarvis.mobile.voice.audio.AudioRouteState
import com.jarvis.mobile.voice.audio.AudioUtils
import com.jarvis.mobile.voice.audio.SilentAudioKeeper
import com.jarvis.mobile.voice.live.GeminiLiveEngine
import org.json.JSONObject
import com.jarvis.mobile.voice.stt.CustomVocabularyCorrector
import com.jarvis.mobile.voice.stt.ServiceSttEngine
import com.jarvis.mobile.voice.stt.SttEngine
import com.jarvis.mobile.voice.tts.AndroidTextToSpeech
import com.jarvis.mobile.voice.tts.TextToSpeechEngine
import com.jarvis.mobile.voice.verifier.ONNXSpeakerVerifier
import com.jarvis.mobile.voice.verifier.SpeakerVerifier
import com.jarvis.mobile.voice.verifier.VoiceTraitAnalyzer
import com.jarvis.mobile.voice.verifier.VoiceTraitEstimate
import com.jarvis.mobile.voice.verifier.VerificationReason
import com.jarvis.mobile.voice.wakeword.WakeKeywordVerifier
import com.jarvis.mobile.voice.wakeword.WakeWordDetector
import com.jarvis.mobile.voice.wakeword.WakeWordDetectorFactory
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.TimeoutCancellationException

enum class WakeSource {
    WAKE_WORD,
    CLAP,
    MEDIA_BUTTON,
    UI_MIC,
    UNKNOWN;

    // Only WAKE_WORD has a usable pre-roll window containing the spoken wake phrase.
    // UI_MIC is a button tap (silence before it), so pre-roll verification would always be
    // inconclusive and the mic button would never reach Listening. UI_MIC starts STT directly
    // and remains public/guest unless a valid owner session already exists.
    fun allowsSpeakerVerification(): Boolean = this == WAKE_WORD

    companion object {
        fun fromString(raw: String): WakeSource = when (raw.uppercase(Locale.US)) {
            "WAKE_WORD" -> WAKE_WORD
            "CLAP" -> CLAP
            "MEDIA_BUTTON", "HEADSET" -> MEDIA_BUTTON
            "UI_MIC" -> UI_MIC
            else -> UNKNOWN
        }
    }
}

/**
 * Centralized Android Foreground Service for J.A.R.V.I.S.
 * Manages Full State Flow with detailed step logging, voice feedback,
 * audio level flow, wake word toggle, 2-Clap detection, SilentAudioKeeper, and Bluetooth Headset:
 * WAKE / CLAP / HEADSET -> VERIFY -> STT -> Brain.ask -> TTS -> STANDBY
 */
class JarvisService : Service() {

    companion object {
        private const val TAG = "JarvisService"

        const val CHANNEL_ID = "jarvis_wake_word_channel"
        const val PROACTIVE_CHANNEL_ID = "jarvis_proactive_channel"
        const val NOTIFICATION_ID = 1001
        private const val PROACTIVE_NOTIFICATION_ID_BASE = 2000

        const val ACTION_START = "com.jarvis.mobile.action.START"
        const val ACTION_STOP = "com.jarvis.mobile.action.STOP"
        const val ACTION_TOGGLE_MUTE = "com.jarvis.mobile.action.TOGGLE_MUTE"
        const val ACTION_TOGGLE_LIVE_MODE = "com.jarvis.mobile.action.TOGGLE_LIVE_MODE"
        const val ACTION_TOGGLE_WAKE = "com.jarvis.mobile.action.TOGGLE_WAKE"
        const val ACTION_SPEAK = "com.jarvis.mobile.action.SPEAK"
        const val EXTRA_SPEAK_TEXT = "extra_speak_text"
        const val ACTION_SPEAK_PROACTIVE = "com.jarvis.mobile.action.SPEAK_PROACTIVE"
        const val EXTRA_PROACTIVE_TEXT = "extra_proactive_text"

        @Volatile
        var activeInstance: JarvisService? = null

        fun speakText(context: Context, text: String) {
            if (text.isBlank()) return
            val instance = activeInstance
            if (instance != null) {
                instance.mainHandler.post {
                    instance.transitionToSpeaking(text)
                }
            } else if (isAppInForeground(context)) {
                val intent = Intent(context, JarvisService::class.java).apply {
                    action = ACTION_SPEAK
                    putExtra(EXTRA_SPEAK_TEXT, text)
                }
                startForegroundServiceSafely(context, intent, text)
            } else {
                postProactiveNotification(context, text)
                Log.i(TAG, "Proactive message posted as Notification (Service not active)")
            }
        }

        fun showNotificationOverlay(
            context: Context,
            category: NotificationCategory,
            appLabel: String,
            title: String,
            body: String,
            speakText: String
        ) {
            val instance = activeInstance ?: return
            instance.wakeOverlayManager?.showNotificationPopup(
                category = category,
                appLabel = appLabel,
                title = title,
                body = body,
                onPrimaryClick = { speakProactiveMessage(context, speakText) }
            )
        }

        fun speakProactiveMessage(context: Context, text: String) {
            if (text.isBlank()) return
            val instance = activeInstance
            if (instance != null) {
                instance.speakProactiveMessage(text)
            } else if (isAppInForeground(context)) {
                val intent = Intent(context, JarvisService::class.java).apply {
                    action = ACTION_SPEAK_PROACTIVE
                    putExtra(EXTRA_PROACTIVE_TEXT, text)
                }
                startForegroundServiceSafely(context, intent, text)
            } else {
                postProactiveNotification(context, text)
                Log.i(TAG, "Proactive message posted as Notification (Service not active)")
            }
        }

        private fun isAppInForeground(context: Context): Boolean {
            val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                ?: return false
            val appProcesses = activityManager.runningAppProcesses ?: return false
            val packageName = context.packageName
            return appProcesses.any { processInfo ->
                processInfo.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND &&
                    processInfo.processName == packageName
            }
        }

        @SuppressLint("NewApi")
        private fun startForegroundServiceSafely(context: Context, intent: Intent, fallbackText: String) {
            val hasMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            if (!hasMic) {
                Log.w(TAG, "RECORD_AUDIO not granted. Cannot start service for speak. Posting notification instead.")
                postProactiveNotification(context, fallbackText)
                return
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                try {
                    context.startForegroundService(intent)
                } catch (e: ForegroundServiceStartNotAllowedException) {
                    Log.w(TAG, "Cannot start FGS from background, posting notification only", e)
                    postProactiveNotification(context, fallbackText)
                } catch (e: IllegalStateException) {
                    Log.w(TAG, "Cannot start Service (Android 8+ BG restriction), posting notification only", e)
                    postProactiveNotification(context, fallbackText)
                }
            } else {
                try {
                    context.startService(intent)
                } catch (e: IllegalStateException) {
                    Log.w(TAG, "Cannot start Service, posting notification only", e)
                    postProactiveNotification(context, fallbackText)
                }
            }
        }

        fun postProactiveNotification(context: Context, text: String) {
            if (text.isBlank()) return
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val channel = NotificationChannel(
                    PROACTIVE_CHANNEL_ID,
                    "J.A.R.V.I.S Proactive Alerts",
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = "Thông báo chủ động từ J.A.R.V.I.S"
                }
                manager?.createNotificationChannel(channel)
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                Log.w(TAG, "Cannot post proactive notification: POST_NOTIFICATIONS permission not granted")
                return
            }

            val openAppIntent = LauncherIntentFactory.createOpenAppIntent(context)
            val pendingIntent = PendingIntent.getActivity(
                context,
                0,
                openAppIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )

            val notification = NotificationCompat.Builder(context, PROACTIVE_CHANNEL_ID)
                .setContentTitle("J.A.R.V.I.S")
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setSmallIcon(com.jarvis.mobile.R.drawable.ic_stat_jarvis)
                .setColor(0xFF3FA9FF.toInt())
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setContentIntent(pendingIntent)
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .build()

            val notificationId = PROACTIVE_NOTIFICATION_ID_BASE + (text.hashCode() and 0x0FFF)
            NotificationManagerCompat.from(context).notify(notificationId, notification)
        }

        const val ACTION_FACE_VERIFY_RESULT = "com.jarvis.mobile.ACTION_FACE_VERIFY_RESULT"
        const val EXTRA_FACE_VERIFIED = "extra_face_verified"
        const val EXTRA_FACE_METHOD = "extra_face_method"
        const val EXTRA_FACE_DETECTED_MS = "extra_face_detected_ms"
        const val EXTRA_FACE_OWNER_ID = "extra_face_owner_id"
        const val EXTRA_FACE_OWNER_LABEL = "extra_face_owner_label"
        private const val TIMEOUT_LISTENING_NO_SPEECH_MS = 15000L
        private const val TIMEOUT_THINKING_MS = 90000L
        private const val TTS_AUDIO_TAIL_DELAY_MS = 300L
        private const val MAX_HISTORY_MESSAGES = 10
        private const val SESSION_TIMEOUT_MS = 30 * 60 * 1000L
        /** Extended sliding owner session TTL (60 minutes from last authenticated activity). */
        const val OWNER_SESSION_TTL_MS = 60 * 60 * 1000L
        /** Maximum absolute lifetime of a voice/face owner session without re-verification (4 hours). */
        const val OWNER_SESSION_MAX_AGE_MS = 4 * 60 * 60 * 1000L
        private const val NOTIFICATION_REFRESH_INTERVAL_MS = 60_000L

        fun computeOwnerExpiresAt(
            verifiedAtElapsedMs: Long,
            lastActivityAtElapsedMs: Long = verifiedAtElapsedMs,
            ttlMs: Long = OWNER_SESSION_TTL_MS,
            maxAgeMs: Long = OWNER_SESSION_MAX_AGE_MS,
            isHeadsetPersistent: Boolean = false
        ): Long {
            if (verifiedAtElapsedMs <= 0L) return 0L
            if (isHeadsetPersistent) return Long.MAX_VALUE
            val slidingExpiry = lastActivityAtElapsedMs + ttlMs
            val absoluteExpiry = verifiedAtElapsedMs + maxAgeMs
            return minOf(slidingExpiry, absoluteExpiry)
        }

        fun computeOwnerRemainingMinutes(
            ownerVerifiedAtElapsedMs: Long,
            nowElapsedMs: Long,
            ttlMs: Long = OWNER_SESSION_TTL_MS
        ): Int {
            if (ownerVerifiedAtElapsedMs <= 0L) return 0
            val ageMs = nowElapsedMs - ownerVerifiedAtElapsedMs
            if (ageMs < 0L || ageMs >= ttlMs) return 0
            val remainingMs = ttlMs - ageMs
            return kotlin.math.ceil(remainingMs / 60_000.0).toInt().coerceAtLeast(1)
        }

        fun formatNotificationStatus(
            state: JarvisState,
            isVerifying: Boolean,
            isOwnerActive: Boolean,
            remainingMinutes: Int,
            isGuestMode: Boolean = false,
            isHeadsetPersistent: Boolean = false
        ): String {
            return when {
                isGuestMode -> "Chế độ khách — đã tắt micro"
                isVerifying -> "Đang xác thực giọng nói..."
                isOwnerActive && isHeadsetPersistent -> "Đã mở khóa — qua tai nghe (không giới hạn)"
                isOwnerActive -> "Đã mở khóa — phiên còn $remainingMinutes phút"
                state is JarvisState.Muted -> "Chế độ công khai — đã tắt micro"
                else -> "Chế độ công khai — sẵn sàng nghe lệnh"
            }
        }

        fun formatNotificationTitle(state: JarvisState): String = when (state) {
            is JarvisState.Standby, is JarvisState.Handoff -> "J.A.R.V.I.S · Sẵn sàng"
            is JarvisState.Listening -> "J.A.R.V.I.S · Đang nghe"
            is JarvisState.Thinking -> "J.A.R.V.I.S · Đang suy nghĩ"
            is JarvisState.Speaking -> "J.A.R.V.I.S · Đang trả lời"
            is JarvisState.LocalOnly -> "J.A.R.V.I.S · Chế độ cục bộ"
            is JarvisState.WaitingApproval -> "J.A.R.V.I.S · Chờ xác nhận"
            is JarvisState.Muted -> "J.A.R.V.I.S · Đang tắt mic"
            is JarvisState.Offline -> "J.A.R.V.I.S · Ngoại tuyến"
            is JarvisState.Error -> "J.A.R.V.I.S · Lỗi"
        }

        fun notificationAccentColor(state: JarvisState): Int = when (state) {
            is JarvisState.Standby, is JarvisState.Handoff -> 0xFF3FA9FF.toInt()
            is JarvisState.Listening -> 0xFF9B5AFF.toInt()
            is JarvisState.Thinking, is JarvisState.WaitingApproval -> 0xFFFF8A3D.toInt()
            is JarvisState.Speaking, is JarvisState.LocalOnly -> 0xFF00E0B0.toInt()
            is JarvisState.Muted -> 0xFF3A5470.toInt()
            is JarvisState.Error -> 0xFFFF5A5F.toInt()
            is JarvisState.Offline -> 0xFF6B7280.toInt()
        }

        fun isSleepCommand(text: String): Boolean {
            val clean = text.lowercase(Locale.getDefault())
                .replace(Regex("[.,!?]"), "")
                .trim()

            val extraKeywords = listOf("lúc", "giờ", "nhắc", "hẹn", "đặt", "báo", "tạo", "bài", "khi", "ngày", "tháng")
            if (extraKeywords.any { clean.contains(it) }) return false

            val wordCount = clean.split("\\s+".toRegex()).filter { it.isNotBlank() }.size
            if (wordCount > 4) return false

            val sleepPhrases = setOf(
                "ngủ", "ngủ đi", "đi ngủ", "đi ngủ đi", "ngủ thôi", "đi ngủ thôi", "ngủ đi jarvis",
                "ngừng", "ngừng đi", "ngừng nghe", "dừng nghe", "tạm nghỉ", "nghỉ đi",
                "tắt mic", "tắt mic đi", "tắt micro", "tắt micro đi",
                "mute", "mute mic", "tạm dừng thu âm"
            )

            return sleepPhrases.contains(clean)
        }

        fun isEmergencyStopCommand(text: String): Boolean {
            val clean = text.lowercase(Locale.getDefault())
                .replace(Regex("[.,!?]"), "")
                .trim()
            val emergencyPhrases = setOf(
                "dừng", "dừng lại", "dừng lại ngay", "dừng khẩn cấp", "dừng ngay", "stop", "emergency stop"
            )
            return emergencyPhrases.contains(clean)
        }

        fun isUserConfirming(text: String): Boolean {
            if (isUserRejecting(text)) return false
            val clean = text.lowercase(Locale.getDefault())
                .replace(Regex("[.,!?]"), " ")
                .trim()
            val confirmPhrases = setOf(
                "đồng ý", "ừ", "ừm", "uh", "ờ", "đúng rồi", "đúng", "có", "ok", "okay", "okie",
                "duyệt", "phê duyệt", "chấp nhận", "xác nhận", "thực hiện đi", "làm đi", "gọi đi", "yes"
            )
            if (confirmPhrases.contains(clean)) return true
            return confirmPhrases.any { phrase ->
                clean.split(Regex("\\s+")).contains(phrase) || clean.contains(phrase)
            }
        }

        fun isUserRejecting(text: String): Boolean {
            val clean = text.lowercase(Locale.getDefault())
                .replace(Regex("[.,!?]"), " ")
                .trim()
            val rejectPhrases = setOf(
                "từ chối", "không", "ko", "k", "hủy", "huỷ", "hủy bỏ", "huỷ bỏ",
                "thôi", "đừng", "bỏ đi", "không đồng ý", "không duyệt", "no", "cancel"
            )
            if (rejectPhrases.contains(clean)) return true
            val words = clean.split(Regex("\\s+"))
            return rejectPhrases.any { phrase ->
                if (phrase.contains(" ")) clean.contains(phrase) else words.contains(phrase)
            }
        }
    }

    inner class LocalBinder : Binder() {
        fun getService(): JarvisService = this@JarvisService
    }

    private val binder = LocalBinder()

    private val _ownerSessionState = MutableStateFlow(OwnerSessionState())
    val ownerSessionState: StateFlow<OwnerSessionState> = _ownerSessionState.asStateFlow()

    /** True only during an active sliding session following successful speaker/face/trusted-BT verification. */
    fun isOwnerSessionAuthenticated(): Boolean {
        val now = SystemClock.elapsedRealtime()
        val current = _ownerSessionState.value
        if (current.isValidAt(now)) return true
        if (current.isAuthenticated && now >= current.expiresAtElapsedMs) {
            revokeOwnerSession("expired")
        }
        return false
    }

    fun getVerifiedOwnerId(): Int? {
        return if (isOwnerSessionAuthenticated()) _ownerSessionState.value.ownerId else null
    }

    fun getOwnerVerifiedAtElapsedMs(): Long {
        return if (isOwnerSessionAuthenticated()) _ownerSessionState.value.verifiedAtElapsedMs else 0L
    }

    private fun getConnectedTrustedHeadsetName(): String? =
        com.jarvis.mobile.security.TrustedBluetoothHelper
            .getConnectedTrustedDeviceName(this)

    private fun isTrustedHeadsetConnected(): Boolean =
        getConnectedTrustedHeadsetName() != null

    fun grantOwnerSessionFromBiometric(ownerId: Int = 1) {
        grantOwnerSession(
            ownerId = ownerId.coerceIn(1, 2),
            source = WakeSource.WAKE_WORD,
            grantedByTrustedBt = false
        )
        scheduleOwnerNotificationRefresh()
        updateNotificationContent(_state.value)
        Log.i(TAG, "Owner session granted via hardware BiometricPrompt (ownerId=$ownerId)")
    }

    private fun grantOwnerSession(
        ownerId: Int,
        source: WakeSource,
        grantedByTrustedBt: Boolean = false,
        nowElapsedMs: Long = SystemClock.elapsedRealtime()
    ) {
        lastSpeakerIsOwner = true
        lastSpeakerOwnerId = ownerId
        ownerVerifiedAtElapsedMs = nowElapsedMs
        ownerVerifiedId = ownerId
        ownerGrantedByTrustedBt = grantedByTrustedBt
        val headsetPersistent = grantedByTrustedBt || isTrustedHeadsetConnected()
        val expiresAt = computeOwnerExpiresAt(
            verifiedAtElapsedMs = nowElapsedMs,
            lastActivityAtElapsedMs = nowElapsedMs,
            isHeadsetPersistent = headsetPersistent
        )
        _ownerSessionState.value = OwnerSessionState(
            isAuthenticated = true,
            ownerId = ownerId,
            source = source,
            verifiedAtElapsedMs = nowElapsedMs,
            lastActivityAtElapsedMs = nowElapsedMs,
            expiresAtElapsedMs = expiresAt,
            isHeadsetPersistent = headsetPersistent
        )
        if (headsetPersistent) {
            cancelOwnerNotificationRefresh()
            Log.i(TAG, "Owner session granted in headset-persistent mode (60m limit bypassed)")
        }
        scope.launch(Dispatchers.IO) {
            runCatching {
                val repo = settingsRepository ?: SettingsRepositoryImpl(applicationContext)
                val appContainer = com.jarvis.mobile.core.di.AppContainer(applicationContext)
                val engine = com.jarvis.mobile.domain.proactive.BriefingEngine(
                    contextSnapshotProvider = appContainer.contextSnapshotProvider,
                    settingsRepository = repo,
                    brain = appContainer.brain,
                    speakCallback = { msg -> speakProactiveMessage(msg) }
                )
                engine.onOwnerAuthenticated(isOwner = true)
            }.onFailure { e ->
                Log.w(TAG, "BriefingEngine trigger failed: ${e.message}")
            }
        }
    }

    private fun touchOwnerSession(nowElapsedMs: Long = SystemClock.elapsedRealtime()) {
        val current = _ownerSessionState.value
        if (!current.isValidAt(nowElapsedMs)) return
        val headsetPersistent = current.isHeadsetPersistent || isTrustedHeadsetConnected()
        val newExpiresAt = computeOwnerExpiresAt(
            verifiedAtElapsedMs = current.verifiedAtElapsedMs,
            lastActivityAtElapsedMs = nowElapsedMs,
            isHeadsetPersistent = headsetPersistent
        )
        _ownerSessionState.value = current.copy(
            lastActivityAtElapsedMs = nowElapsedMs,
            expiresAtElapsedMs = newExpiresAt,
            isHeadsetPersistent = headsetPersistent
        )
    }

    private val btDisconnectGraceMs = 3_000L
    private val btDisconnectRunnable = Runnable {
        val trustedName = getConnectedTrustedHeadsetName()
        if (trustedName != null) {
            syncOwnerSessionWithTrustedHeadset(connected = true, trustedDeviceName = trustedName)
        } else {
            syncOwnerSessionWithTrustedHeadset(connected = false, trustedDeviceName = null)
        }
    }

    private fun scheduleTrustedBtDisconnectCheck() {
        mainHandler.removeCallbacks(btDisconnectRunnable)
        mainHandler.postDelayed(btDisconnectRunnable, btDisconnectGraceMs)
    }

    private fun syncOwnerSessionWithTrustedHeadset(
        connected: Boolean,
        trustedDeviceName: String? = null,
        nowElapsedMs: Long = SystemClock.elapsedRealtime()
    ) {
        val current = _ownerSessionState.value
        if (connected) {
            mainHandler.removeCallbacks(btDisconnectRunnable)
            if (!current.isValidAt(nowElapsedMs)) {
                val label = trustedDeviceName ?: getConnectedTrustedHeadsetName() ?: "Bluetooth"
                lastSpeakerName = label
                grantOwnerSession(
                    ownerId = 1,
                    source = WakeSource.WAKE_WORD,
                    grantedByTrustedBt = true,
                    nowElapsedMs = nowElapsedMs
                )
                updateNotificationContent(_state.value)
                Log.i(TAG, "Trusted headset connected ($label) -> auto-granted persistent owner session")
            } else if (!current.isHeadsetPersistent) {
                _ownerSessionState.value = current.copy(
                    lastActivityAtElapsedMs = nowElapsedMs,
                    expiresAtElapsedMs = Long.MAX_VALUE,
                    isHeadsetPersistent = true
                )
                cancelOwnerNotificationRefresh()
                updateNotificationContent(_state.value)
                Log.i(TAG, "Trusted headset connected -> upgraded active owner session to persistent mode")
            }
            return
        }

        if (ownerGrantedByTrustedBt) {
            revokeOwnerSession("trusted_bt_disconnected")
            updateNotificationContent(_state.value)
            return
        }

        if (current.isAuthenticated && current.isHeadsetPersistent) {
            // Preserve verifiedAtElapsedMs for fresh-verification security checks,
            // and start a 60-minute sliding grace window after removing the trusted headset.
            _ownerSessionState.value = current.copy(
                lastActivityAtElapsedMs = nowElapsedMs,
                expiresAtElapsedMs = nowElapsedMs + OWNER_SESSION_TTL_MS,
                isHeadsetPersistent = false
            )
            scheduleOwnerNotificationRefresh()
            updateNotificationContent(_state.value)
            Log.i(TAG, "Trusted headset disconnected -> downgraded owner session to 60m TTL")
        }
    }

    fun revokeOwnerSession(reason: String = "manual") {
        val wasActive = _ownerSessionState.value.isAuthenticated || lastSpeakerIsOwner
        ownerGrantedByTrustedBt = false
        lastSpeakerIsOwner = false
        lastSpeakerOwnerId = null
        ownerVerifiedAtElapsedMs = 0L
        ownerVerifiedId = null
        _ownerSessionState.value = OwnerSessionState()
        cancelOwnerNotificationRefresh()
        if (wasActive) {
            Log.i(TAG, "Owner session revoked (reason=$reason)")
        }
    }

    @Volatile
    private var pausedForExternalStt = false

    fun pauseForExternalStt() {
        try {
            if (Looper.myLooper() != Looper.getMainLooper()) {
                mainHandler.post { pauseForExternalStt() }
                return
            }
            pausedForExternalStt = true
            try { detector?.stopListening() } catch (e: Exception) { Log.w(TAG, "Error stopping detector: ${e.message}") }
            try {
                audioPipeline?.release()
                audioPipeline = null
            } catch (e: Exception) {
                Log.w(TAG, "Error releasing AudioPipeline for external STT: ${e.message}")
            }
            Log.i(TAG, "Paused AudioPipeline for external STT")
        } catch (e: Exception) {
            Log.e(TAG, "Error in pauseForExternalStt: ${e.message}", e)
        }
    }

    fun resumeFromExternalStt() {
        try {
            if (Looper.myLooper() != Looper.getMainLooper()) {
                mainHandler.post { resumeFromExternalStt() }
                return
            }
            if (!pausedForExternalStt) return
            pausedForExternalStt = false
            if (_state.value is JarvisState.Standby || _state.value is JarvisState.Muted || _state.value is JarvisState.Listening) {
                try {
                    transitionToStandby()
                } catch (e: Exception) {
                    Log.e(TAG, "Error transitioning to standby in resumeFromExternalStt: ${e.message}", e)
                }
                Log.i(TAG, "Resumed AudioPipeline after external STT")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error in resumeFromExternalStt: ${e.message}", e)
        }
    }

    suspend fun measureAmbientNoiseFloor(
        durationMs: Long = 1500L,
        onLevel: ((dbfs: Double) -> Unit)? = null
    ): Double {
        val chunks = captureEnrollmentPhrase(durationMs = durationMs, onLevel = onLevel)
        if (chunks.isEmpty()) return 50.0
        val rmsValues = chunks.map { AudioUtils.computeRms(it) }.sorted()
        val idx = ((rmsValues.size - 1) * 0.25).toInt().coerceIn(0, rmsValues.lastIndex)
        return rmsValues[idx].coerceAtLeast(30.0)
    }

    suspend fun captureEnrollmentPhrase(
        durationMs: Long = 2500L,
        onLevel: ((dbfs: Double) -> Unit)? = null
    ): List<ByteArray> {
        require(durationMs > 0L) { "Thời lượng thu âm phải lớn hơn 0 ms" }

        var resumeDetectors = false
        var startedTempPipeline = false
        try {
            val pipeline = withContext(Dispatchers.Main.immediate) {
                if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    throw IllegalStateException("Chưa được cấp quyền ghi âm")
                }
                if (_state.value !is JarvisState.Standby && _state.value !is JarvisState.Muted) {
                    throw IllegalStateException("Dịch vụ chưa ở trạng thái chờ để thu mẫu giọng")
                }
                var activePipeline = audioPipeline
                if (activePipeline == null) {
                    activePipeline = AudioPipeline()
                    audioPipeline = activePipeline
                    startedTempPipeline = true
                }
                if (!activePipeline.isRunning()) {
                    activePipeline.start()
                    startedTempPipeline = true
                }
                if (!activePipeline.isRunning()) {
                    throw IllegalStateException("AudioPipeline không thu âm; microphone có thể đang bận")
                }

                detector?.stopListening()
                resumeDetectors = true
                activePipeline
            }

            val phraseChunks = mutableListOf<ByteArray>()
            coroutineScope {
                // SharedFlow is hot; UNDISPATCHED starts collection before the duration timer.
                val collectJob = launch(start = CoroutineStart.UNDISPATCHED) {
                    pipeline.pcmFlow.collect { chunk ->
                        phraseChunks.add(chunk.data.copyOf())
                        onLevel?.invoke(
                            com.jarvis.mobile.voice.verifier.EnrollmentQualityEvaluator.computeDbfs(
                                AudioUtils.computeRms(chunk.data)
                            )
                        )
                    }
                }
                try {
                    delay(durationMs)
                } finally {
                    collectJob.cancelAndJoin()
                }
            }
            if (phraseChunks.isEmpty()) {
                throw IllegalStateException("Không thu được audio từ microphone")
            }
            return phraseChunks
        } finally {
            if (startedTempPipeline && (isGuestModeEnabled || !_wakeWordOn.value)) {
                withContext(NonCancellable + Dispatchers.Main.immediate) {
                    audioPipeline?.release()
                    audioPipeline = null
                }
            }
            if (resumeDetectors) {
                withContext(NonCancellable + Dispatchers.Main.immediate) { transitionToStandby() }
            }
        }
    }

    private val _state = MutableStateFlow<JarvisState>(JarvisState.Standby)
    val state: StateFlow<JarvisState> = _state.asStateFlow()

    private val _audioLevel = MutableStateFlow(0f)
    val audioLevel: StateFlow<Float> = _audioLevel.asStateFlow()

    private val _isLocalLlmActive = MutableStateFlow(false)
    val isLocalLlmActive: StateFlow<Boolean> = _isLocalLlmActive.asStateFlow()

    private val _wakeWordOn = MutableStateFlow(false)
    val wakeWordOn: StateFlow<Boolean> = _wakeWordOn.asStateFlow()

    private val _kwsScore = MutableStateFlow<Float?>(null)
    val kwsScore: StateFlow<Float?> = _kwsScore.asStateFlow()

    private val _conversationVersion = MutableStateFlow(0L)
    val conversationVersion: StateFlow<Long> = _conversationVersion.asStateFlow()

    // Cờ trạng thái: Đánh dấu đang có luồng tương tác thoại (thu âm STT hoặc phát âm TTS)
    private val _isInteractingViaVoice = MutableStateFlow(false)
    val isInteractingViaVoice: StateFlow<Boolean> = _isInteractingViaVoice.asStateFlow()

    // Cờ trạng thái: Đánh dấu ứng dụng đang hoạt động ở Chế độ Giọng nói (Voice Mode). Chặn Popup UI.
    private val _isVoiceMode = MutableStateFlow(false)
    val isVoiceMode: StateFlow<Boolean> = _isVoiceMode.asStateFlow()

    // Cờ trạng thái: Đánh dấu đang trong tiến trình chờ xác nhận bằng giọng nói
    private val _isWaitingForVoiceConfirm = MutableStateFlow(false)
    val isWaitingForVoiceConfirm: StateFlow<Boolean> = _isWaitingForVoiceConfirm.asStateFlow()

    private var chatRepo: ChatRepository? = null
    private var settingsRepository: SettingsRepository? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(Dispatchers.Main + Job())

    private var audioPipeline: AudioPipeline? = null
    private var audioRouteManager: AudioRouteManager? = null
    private var detector: WakeWordDetector? = null
    private var wakeKeywordVerifier: WakeKeywordVerifier? = null
    private var sttEngine: SttEngine? = null
    private var currentSttEngineType: SttEngineType = SttEngineType.AUTO
    private var tts: TextToSpeechEngine? = null
    private var wakeOverlayManager: WakeOverlayManager? = null
    private val pendingSentenceQueue = mutableListOf<String>()
    @Volatile
    private var isSentenceStreamingActive = false
    @Volatile
    private var isReinitializingTts = false
    private var pendingRetrySpeakText: String? = null
    private var lastAttemptedProactiveText: String? = null
    private var brain: Brain? = null
    private var toolExecutor: ToolExecutor? = null
    private var db: JarvisDatabase? = null
    private var verifier: SpeakerVerifier? = null
    @Volatile
    private var lastVoiceTrait: VoiceTraitEstimate? = null
    @Volatile
    private var lastSpeakerLabel: String? = null
    private var policyEngine: PolicyEngine? = null
    private var silentKeeper: SilentAudioKeeper? = null
    private var audioFocusManager: AudioFocusManager? = null
    private var pausedExternalMediaForListening = false
    private val pausedExternalMediaPackages = mutableSetOf<String>()

    private var listeningTimeoutRunnable: Runnable? = null
    private var listeningTimerKind: String = "none"
    private var listeningSessionSeq: Long = 0L
    private var listeningSessionId: Long = 0L
    @Volatile
    private var finalizedListeningSessionId: Long = -1L
    private val vocabularyCorrector by lazy { CustomVocabularyCorrector(db) }
    private var thinkingTimeoutRunnable: Runnable? = null
    private var thinkingJob: Job? = null
    private var bargeInJob: Job? = null
    private var listeningSetupJob: Job? = null
    private var currentThinkingRequestId = 0L
    private val sessionHistory = mutableListOf<ChatMessage>()
    private var lastObservedSessionVersion = -1L
    private var lastInteractionTimeMs = 0L
    private var activeErrorSpeech = false
    // Cờ đánh dấu JARVIS đang chuẩn bị phát câu hỏi xin phép phê duyệt qua TTS
    @Volatile
    private var awaitingConfirmation = false
    // Cờ đánh dấu JARVIS đã phát xong câu hỏi và đang mở Microphone chờ người dùng trả lời "Đồng ý" / "Hủy"
    @Volatile
    private var isListeningForConfirmation = false
    private var isFollowUpListening = false
    private var followUpTurnCount = 0
    private var endSessionAfterSpeech = false
    private var lastSpeechWasProactive = false
    private var lastSpeechWasError = false
    // Lưu trữ in-memory tác vụ thoại đang chờ phê duyệt (tránh mất trạng thái RAM)
    private var pendingVoiceAction: JSONObject? = null
    private var pendingVoiceToolName: String? = null
    @Volatile
    private var lastSpeakerIsOwner = false
    @Volatile
    private var ownerVerifiedAtElapsedMs = 0L
    @Volatile
    private var ownerVerifiedId: Int? = null
    private var ownerGrantedByTrustedBt = false
    @Volatile
    private var lastSpeakerOwnerId: Int? = null
    @Volatile
    private var lastSpeakerName: String? = null
    private var lastSpeakerVerifyScore = 0.0f
    private var lastSpeakerSource = WakeSource.UNKNOWN.name
    @Volatile
    private var wakeEnabledSetting = false
    @Volatile
    private var wakeOwnerOnly = true
    private var headsetButtonEnabled = false
    @Volatile
    private var isGuestModeEnabled = false
    private var lastGuestRejectTimeMs = 0L
    @Volatile
    private var userMutedSetting = false
    @Volatile
    private var alwaysOnBackground = false
    private var backgroundWakeLock: PowerManager.WakeLock? = null

    private fun syncBackgroundWakeLock() {
        val shouldHold = _wakeWordOn.value && alwaysOnBackground && !isGuestModeEnabled && !userMutedSetting
        try {
            if (shouldHold) {
                if (backgroundWakeLock == null) {
                    val pm = getSystemService(POWER_SERVICE) as? PowerManager
                    backgroundWakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Jarvis::WakeWordLock")?.apply {
                        setReferenceCounted(false)
                    }
                }
                if (backgroundWakeLock?.isHeld != true) {
                    backgroundWakeLock?.acquire()
                    Log.i(TAG, "Acquired PARTIAL_WAKE_LOCK for always-on background wake word")
                }
            } else if (backgroundWakeLock?.isHeld == true) {
                backgroundWakeLock?.release()
                Log.i(TAG, "Released PARTIAL_WAKE_LOCK")
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to update PARTIAL_WAKE_LOCK: ${e.message}")
        }
    }
    @Volatile
    private var hapticFeedbackEnabled = true
    @Volatile
    private var soundFeedbackEnabled = false
    @Volatile
    private var isVerifyingSpeaker = false
    private var ownerNotificationRefreshRunnable: Runnable? = null
    private var screenStateReceiver: BroadcastReceiver? = null
    private var geminiLiveEngine: GeminiLiveEngine? = null
    private var isLiveModeEnabled = false
    private var preferLiveMode = BuildConfig.ENABLE_LIVE_MODE
    private var liveFallbackInProgress = false
    private var liveFallbackUntilElapsedMs = 0L
    private var mediaSession: MediaSessionCompat? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var connectivityManager: ConnectivityManager? = null
    private var thermalListener: Any? = null
    private var bluetoothReceiver: BluetoothReceiver? = null
    private var audioDeviceCallback: android.media.AudioDeviceCallback? = null
    private var dynamicBatteryReceiver: BatteryReceiver? = null

    private val powerConnectionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val action = intent?.action
            Log.d(TAG, "PowerReceiver received event: $action")
            if (action == Intent.ACTION_POWER_CONNECTED) {
                ProactiveEventEngine.getInstance(this@JarvisService).onEventOccurred("POWER_CONNECTED", "Thiết bị đã cắm sạc")
            } else if (action == Intent.ACTION_POWER_DISCONNECTED) {
                ProactiveEventEngine.getInstance(this@JarvisService).onEventOccurred("POWER_DISCONNECTED", "Thiết bị đã rút sạc")
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        activeInstance = this
        Log.d(TAG, "JarvisService onCreate")

        createNotificationChannel()
        setupMediaSession()

        val powerFilter = IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(powerConnectionReceiver, powerFilter, RECEIVER_EXPORTED)
            } else {
                registerReceiver(powerConnectionReceiver, powerFilter)
            }
            Log.i(TAG, "Registered powerConnectionReceiver dynamically in JarvisService")
        } catch (e: Exception) {
            Log.w(TAG, "Failed to register powerConnectionReceiver dynamically: ${e.message}")
        }

        audioRouteManager = AudioRouteManager.getInstance(this)

        val btReceiver = BluetoothReceiver(
            onBluetoothConnected = {
                Log.i(TAG, "BLUETOOTH_CONNECTED: applying STANDBY audio route")
                getConnectedTrustedHeadsetName()?.let { trustedName ->
                    syncOwnerSessionWithTrustedHeadset(connected = true, trustedDeviceName = trustedName)
                }
                audioRouteManager?.applyForState(AudioRouteState.STANDBY)
                sttEngine?.resetRecognizer()
            },
            onBluetoothDisconnected = {
                val trustedName = getConnectedTrustedHeadsetName()
                if (trustedName != null) {
                    syncOwnerSessionWithTrustedHeadset(connected = true, trustedDeviceName = trustedName)
                } else {
                    scheduleTrustedBtDisconnectCheck()
                }
                val wasListening = _state.value is JarvisState.Listening
                if (wasListening) {
                    Log.w(TAG, "A1: BT disconnected mid-Listening; canceling setup and transitioning to Standby")
                    listeningSetupJob?.cancel()
                    listeningSetupJob = null
                    runCatching { sttEngine?.stopListening() }
                    transitionToStandby()
                    sttEngine?.resetRecognizer()
                } else {
                    Log.i(TAG, "A1: BLUETOOTH_DISCONNECTED: restoring STANDBY audio route")
                    audioRouteManager?.applyForState(AudioRouteState.STANDBY)
                    sttEngine?.resetRecognizer()
                    audioFocusManager?.abandonFocus()
                }
            }
        )
        bluetoothReceiver = btReceiver
        val btFilter = IntentFilter().apply {
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(BluetoothAdapter.ACTION_CONNECTION_STATE_CHANGED)
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            addAction(Intent.ACTION_HEADSET_PLUG)
            addAction(AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED)
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(btReceiver, btFilter, RECEIVER_EXPORTED)
            } else {
                registerReceiver(btReceiver, btFilter)
            }
            Log.i(TAG, "Registered BluetoothReceiver dynamically in JarvisService")
        } catch (e: Exception) {
            Log.w(TAG, "Failed to register BluetoothReceiver dynamically: ${e.message}")
        }

        // Listen to AudioManager device changes directly (avoids ACL_CONNECTED race condition)
        val btAudioManager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val deviceCallback = object : android.media.AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out android.media.AudioDeviceInfo>?) {
                getConnectedTrustedHeadsetName()?.let { trustedName ->
                    syncOwnerSessionWithTrustedHeadset(connected = true, trustedDeviceName = trustedName)
                }
            }

            override fun onAudioDevicesRemoved(removedDevices: Array<out android.media.AudioDeviceInfo>?) {
                val trustedName = getConnectedTrustedHeadsetName()
                if (trustedName != null) {
                    syncOwnerSessionWithTrustedHeadset(connected = true, trustedDeviceName = trustedName)
                } else {
                    scheduleTrustedBtDisconnectCheck()
                }
            }
        }
        audioDeviceCallback = deviceCallback
        try {
            btAudioManager?.registerAudioDeviceCallback(deviceCallback, mainHandler)
            getConnectedTrustedHeadsetName()?.let { trustedName ->
                syncOwnerSessionWithTrustedHeadset(connected = true, trustedDeviceName = trustedName)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to register AudioDeviceCallback: ${e.message}")
        }

        val batteryRcvr = BatteryReceiver()
        dynamicBatteryReceiver = batteryRcvr
        val batteryFilter = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_BATTERY_LOW)
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(batteryRcvr, batteryFilter, RECEIVER_EXPORTED)
            } else {
                registerReceiver(batteryRcvr, batteryFilter)
            }
            Log.i(TAG, "Registered BatteryReceiver dynamically in JarvisService")
        } catch (e: Exception) {
            Log.w(TAG, "Failed to register BatteryReceiver dynamically: ${e.message}")
        }

        connectivityManager = getSystemService(CONNECTIVITY_SERVICE) as? ConnectivityManager
        val cm = connectivityManager
        if (cm != null) {
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onLost(network: Network) {
                    super.onLost(network)
                    Log.d(TAG, "Network lost detected via NetworkCallback; notifying ProactiveEventEngine")
                    ProactiveEventEngine.getInstance(this@JarvisService).onEventOccurred("NETWORK_LOST", "Mất kết nối mạng")
                }
            }
            networkCallback = callback
            try {
                cm.registerDefaultNetworkCallback(callback)
                Log.i(TAG, "Default network callback registered in JarvisService")
            } catch (e: Exception) {
                Log.w(TAG, "Failed to register default network callback: ${e.message}")
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val powerManager = getSystemService(POWER_SERVICE) as? PowerManager
            if (powerManager != null) {
                val listener = PowerManager.OnThermalStatusChangedListener { status ->
                    if (status >= PowerManager.THERMAL_STATUS_SEVERE) {
                        Log.w(TAG, "Thermal status changed to SEVERE/CRITICAL ($status)")
                        ProactiveEventEngine.getInstance(this@JarvisService).onEventOccurred("THERMAL_HIGH", status.toString())
                    }
                }
                thermalListener = listener
                try {
                    powerManager.addThermalStatusListener(listener)
                    Log.i(TAG, "Added thermal status listener")
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to add thermal status listener: ${e.message}")
                }
            }
        }

        audioFocusManager = AudioFocusManager.getInstance(this)

        silentKeeper = SilentAudioKeeper()
        silentKeeper?.start()

        db = try {
            JarvisDatabase.getInstance(this)
        } catch (e: DatabaseCorruptedException) {
            val message = "Không thể mở DB. Vui lòng khôi phục từ backup hoặc xoá dữ liệu app."
            Log.e("DatabaseInit", message, e)
            updateState(JarvisState.Error(message))
            return
        }
        val executor = ToolExecutor(db = db, context = this)
        toolExecutor = executor
        policyEngine = PolicyEngine()

        val repo = SettingsRepositoryImpl(this)
        settingsRepository = repo

        brain = LocalBrain(
            apiKey = BuildConfig.GEMINI_API_KEY,
            model = BuildConfig.GEMINI_MODEL,
            thinkingLevel = BuildConfig.GEMINI_THINKING_LEVEL,
            toolExecutor = executor,
            settingsRepository = repo,
            memoryRepository = db?.let { MemoryRepositoryImpl(it) },
            usageRepository = db?.let { UsageRepositoryImpl(it) }
        )
        chatRepo = (applicationContext as? com.jarvis.mobile.JarvisApplication)?.container?.chatRepository
            ?: db?.let { ChatRepositoryImpl(it) }

        val speakersDb = runCatching { SpeakersDatabase.getInstance(this) }
            .onFailure { Log.e("DatabaseInit", "Unable to open speakers.db; owner verification will fail closed", it) }
            .getOrNull()
        val cipher = SpeakerCipher()
        verifier = ONNXSpeakerVerifier(
            context = this,
            speakersDb = speakersDb,
            cipher = cipher,
            noiseFloorProvider = { audioPipeline?.getNoiseFloorRms() ?: 0.0 }
        )

        audioPipeline = AudioPipeline()

        val initialWake = runBlocking(Dispatchers.IO) {
            withTimeoutOrNull(1000L) { repo.wakeSettingsFlow.first() }
        }
        val wakeSensitivity = initialWake?.sensitivity ?: 0.55f
        val initialMuted = runBlocking(Dispatchers.IO) {
            withTimeoutOrNull(1000L) { repo.isUserMuted() }
        } ?: false
        val currentThreshold = runBlocking(Dispatchers.IO) {
            withTimeoutOrNull(1000L) { repo.getKwsThreshold(0.3f) }
        } ?: 0.3f
        hapticFeedbackEnabled = runBlocking(Dispatchers.IO) {
            withTimeoutOrNull(1000L) { repo.isHapticFeedbackEnabled() }
        } ?: true
        soundFeedbackEnabled = runBlocking(Dispatchers.IO) {
            withTimeoutOrNull(1000L) { repo.isSoundFeedbackEnabled() }
        } ?: false

        wakeEnabledSetting = initialWake?.enabled ?: false
        wakeOwnerOnly = initialWake?.ownerOnly ?: true
        headsetButtonEnabled = initialWake?.headsetButton ?: false
        alwaysOnBackground = (initialWake?.background == true) || (initialWake?.alwaysOnBackground == true)
        userMutedSetting = initialMuted
        _wakeWordOn.value = wakeEnabledSetting && !userMutedSetting
        syncBackgroundWakeLock()

        wakeOverlayManager = WakeOverlayManager(this)
        if (wakeEnabledSetting) {
            wakeOverlayManager?.checkAndRequestPermission()
        }

        val accessKey = try {
            val field = BuildConfig::class.java.getField("PORCUPINE_ACCESS_KEY")
            field.get(null) as? String
        } catch (_: Exception) {
            ""
        }

        val audioManager = getSystemService(AUDIO_SERVICE) as? AudioManager
        val isExternalMediaPlaying: () -> Boolean = {
            val musicActive = audioManager?.isMusicActive == true
            val playbackActive = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && audioManager != null) {
                runCatching {
                    audioManager.activePlaybackConfigurations.any { cfg ->
                        val usage = cfg.audioAttributes.usage
                        usage == android.media.AudioAttributes.USAGE_MEDIA ||
                            usage == android.media.AudioAttributes.USAGE_GAME ||
                            usage == android.media.AudioAttributes.USAGE_UNKNOWN
                    }
                }.getOrDefault(false)
            } else {
                false
            }
            musicActive || playbackActive
        }
        detector = WakeWordDetectorFactory.create(
            context = this,
            porcupineKey = accessKey,
            // Respect user-configured threshold with safe lower floors for 24/7 operation.
            // Keep single-word "jarvis" stricter than two-word "hey jarvis" to curb false wakes.
            threshold = maxOf(currentThreshold, 0.40f),
            thresholdJarvis = maxOf(currentThreshold + 0.15f, 0.55f),
            thresholdAssistant = maxOf(0.55f, currentThreshold),
            sensitivity = wakeSensitivity,
            isMediaPlayingProvider = isExternalMediaPlaying,
            onScore = { score ->
                _kwsScore.value = score
            }
        )
        if (detector == null) {
            Log.i(TAG, "WakeWordDetectorFactory returned null. Tap-only mode active.")
        }
        wakeKeywordVerifier = WakeKeywordVerifier(this)

        val screenReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                when (intent?.action) {
                    Intent.ACTION_SCREEN_OFF -> {
                        if (!alwaysOnBackground) {
                            Log.i(TAG, "Screen OFF and alwaysOnBackground=false -> muting & releasing AudioRecord")
                            transitionToMuted(fromUserAction = false)
                        } else {
                            Log.i(TAG, "Screen OFF and alwaysOnBackground=true -> keeping mic active")
                        }
                    }
                    Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> {
                        if (wakeEnabledSetting && !userMutedSetting && !isLiveModeEnabled) {
                            Log.i(TAG, "Screen ON/UNLOCKED and wake_enabled=true -> re-arming Standby")
                            _wakeWordOn.value = true
                            transitionToStandby()
                        }
                    }
                }
            }
        }
        screenStateReceiver = screenReceiver
        val screenFilter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(screenReceiver, screenFilter, RECEIVER_NOT_EXPORTED)
            } else {
                registerReceiver(screenReceiver, screenFilter)
            }
            Log.i(TAG, "Registered screenStateReceiver dynamically in JarvisService")
        } catch (e: Exception) {
            Log.w(TAG, "Failed to register screenStateReceiver: ${e.message}")
        }

        scope.launch {
            repo.wakeSettingsFlow.collect { wakeSettings ->
                wakeEnabledSetting = wakeSettings.enabled
                alwaysOnBackground = wakeSettings.background || wakeSettings.alwaysOnBackground
                wakeOwnerOnly = wakeSettings.ownerOnly
                headsetButtonEnabled = wakeSettings.headsetButton
                _wakeWordOn.value = wakeEnabledSetting && !userMutedSetting && !isLiveModeEnabled
                (detector as? com.jarvis.mobile.voice.wakeword.OpenWakeWordDetector)?.updateSensitivity(wakeSettings.sensitivity)
                syncBackgroundWakeLock()
            }
        }
        scope.launch {
            repo.isUserMutedFlow.collect { muted ->
                userMutedSetting = muted
                _wakeWordOn.value = wakeEnabledSetting && !userMutedSetting && !isLiveModeEnabled
                syncBackgroundWakeLock()
            }
        }
        scope.launch {
            repo.hapticFeedbackEnabledFlow.collect { enabled ->
                hapticFeedbackEnabled = enabled
            }
        }
        scope.launch {
            repo.soundFeedbackEnabledFlow.collect { enabled ->
                soundFeedbackEnabled = enabled
            }
        }
        scope.launch {
            repo.guestModeEnabledFlow.collect { enabled ->
                val changed = isGuestModeEnabled != enabled
                isGuestModeEnabled = enabled
                updateNotificationContent(_state.value)
                if (changed && (_state.value is JarvisState.Standby || _state.value is JarvisState.Muted)) {
                    transitionToStandby(hapticOnListeningEnd = false)
                }
            }
        }
        sttEngine = ServiceSttEngine(this)
        scope.launch {
            repo.sttEngineFlow.distinctUntilChanged().collect { type ->
                if (type == currentSttEngineType) return@collect
                if (_state.value is JarvisState.Listening || isListeningForConfirmation) {
                    Log.w(TAG, "STT engine change to $type ignored while Listening; keeping current engine")
                    return@collect
                }
                sttEngine?.destroy()
                sttEngine = ServiceSttEngine(this@JarvisService, sttEngineType = type)
                currentSttEngineType = type
                Log.i(TAG, "Updated STT Engine type: $type")
            }
        }
        initTtsEngine()
        com.jarvis.mobile.receiver.JarvisWatchdogReceiver.schedule(this)
    }

    private fun initTtsEngine() {
        tts = AndroidTextToSpeech(this)
        tts?.initialize(object : TextToSpeechEngine.Listener {
            override fun onInitialized(success: Boolean) {
                Log.d(TAG, "TTS initialized success=$success")
                if (success) {
                    val retry = pendingRetrySpeakText
                    pendingRetrySpeakText = null
                    if (!retry.isNullOrBlank()) {
                        Log.i(TAG, "TTS re-bound -> retrying pending proactive speech")
                        mainHandler.post { transitionToSpeaking(retry, isProactive = true) }
                    }
                }
            }

            override fun onSpeechStarted() {
                if (!activeErrorSpeech) {
                    updateState(JarvisState.Speaking(text = ""))
                }
            }

            override fun onSentenceStarted(sentence: String) {
                if (!activeErrorSpeech && sentence.isNotBlank()) {
                    updateState(JarvisState.Speaking(text = sentence))
                }
            }

            override fun onSpeechCompleted() {
                Log.d(TAG, "TTS speech completed. Tail delay ($TTS_AUDIO_TAIL_DELAY_MS ms)")
                Log.i(TAG, "TTS done: scoActive=${audioRouteManager?.isScoActive()}, route=${audioRouteManager?.currentState()}")
                val wasProactive = lastSpeechWasProactive
                val wasError = lastSpeechWasError || activeErrorSpeech
                val shouldEndSession = endSessionAfterSpeech
                lastSpeechWasProactive = false
                lastSpeechWasError = false
                endSessionAfterSpeech = false
                isSentenceStreamingActive = false
                pendingSentenceQueue.clear()
                activeErrorSpeech = false
                _audioLevel.value = 0f
                val canFollowUp = !awaitingConfirmation && !restoreMutedAfterSpeech &&
                    !shouldEndSession &&
                    !wasProactive && !wasError &&
                    _isVoiceMode.value &&
                    checkSelfPermission(Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED
                if (awaitingConfirmation) {
                    restoreMutedAfterSpeech = false
                    isListeningForConfirmation = true
                    isFollowUpListening = false
                    mainHandler.postDelayed({
                        transitionToListening(System.currentTimeMillis())
                    }, TTS_AUDIO_TAIL_DELAY_MS)
                } else if (restoreMutedAfterSpeech) {
                    restoreMutedAfterSpeech = false
                    isFollowUpListening = false
                    followUpTurnCount = 0
                    Log.i(TAG, "Mute-Fix: Restoring Muted state after proactive TTS completed")
                    mainHandler.postDelayed({
                        transitionToMuted()
                    }, TTS_AUDIO_TAIL_DELAY_MS)
                } else if (canFollowUp) {
                    // Open a quiet 4.5s follow-up listening window after every normal TTS reply
                    // so multi-turn voice chats flow naturally without re-saying "Hey Jarvis".
                    isFollowUpListening = true
                    followUpTurnCount++
                    Log.i(TAG, "Follow-up window armed (turn=$followUpTurnCount, timeout=4.5s)")
                    mainHandler.postDelayed({
                        transitionToListening(System.currentTimeMillis())
                    }, TTS_AUDIO_TAIL_DELAY_MS)
                } else {
                    isFollowUpListening = false
                    followUpTurnCount = 0
                    Log.i(
                        TAG,
                        "TTS complete -> STANDBY (wasProactive=$wasProactive, wasError=$wasError, " +
                            "endSession=$shouldEndSession, voiceMode=${_isVoiceMode.value})"
                    )
                    mainHandler.postDelayed({
                        transitionToStandby()
                    }, TTS_AUDIO_TAIL_DELAY_MS)
                }
            }

            override fun onError(message: String) {
                Log.e(TAG, "TTS error: $message")
                isSentenceStreamingActive = false
                pendingSentenceQueue.clear()
                activeErrorSpeech = false
                awaitingConfirmation = false
                isListeningForConfirmation = false
                _audioLevel.value = 0f

                if (!isReinitializingTts && (message.contains("khôi phục") || message.contains("Lỗi") || message.contains("connection"))) {
                    isReinitializingTts = true
                    if (!lastAttemptedProactiveText.isNullOrBlank() && pendingRetrySpeakText == null) {
                        pendingRetrySpeakText = lastAttemptedProactiveText
                        lastAttemptedProactiveText = null
                    }
                    Log.i(TAG, "TTS re-initialized due to connection loss (retryPending=${pendingRetrySpeakText != null})")
                    try {
                        tts?.shutdown()
                    } catch (_: Exception) {}
                    initTtsEngine()
                    isReinitializingTts = false
                }

                if (restoreMutedAfterSpeech) {
                    restoreMutedAfterSpeech = false
                    Log.i(TAG, "Mute-Fix: Restoring Muted state after proactive TTS error")
                    transitionToMuted()
                } else {
                    transitionToStandby()
                }
            }
        })

        scope.launch {
            settingsRepository?.voiceSettingsFlow?.collect { voiceSettings ->
                tts?.setVolume(voiceSettings.volume)
                tts?.setSpeechRate(voiceSettings.rate)
                tts?.setPitch(voiceSettings.pitch)
            }
        }
    }

    fun speakProactiveMessage(text: String) {
        if (text.isBlank()) return
        mainHandler.post {
            val currentState = _state.value
            Log.d(TAG, "Preparing proactive speech. Service state: $currentState")
            if (currentState is JarvisState.Speaking ||
                currentState is JarvisState.Listening ||
                currentState is JarvisState.Thinking
            ) {
                Log.d(TAG, "Proactive speech blocked: service busy ($currentState)")
                Log.i(TAG, "Proactive message skipped: JARVIS is currently busy in state $currentState")
                return@post
            }
            if (currentState is JarvisState.Muted) {
                restoreMutedAfterSpeech = true
                Log.i(TAG, "Mute-Fix: Allowing proactive TTS while Muted; will restore Muted after speech.")
            } else {
                restoreMutedAfterSpeech = false
            }
            Log.i(TAG, "Speaking proactive message: $text")
            lastAttemptedProactiveText = text
            lastSpeechWasProactive = true
            transitionToSpeaking(text, isProactive = true)
        }
    }

    fun setWakeWordEnabled(on: Boolean) {
        wakeEnabledSetting = on
        userMutedSetting = !on
        scope.launch(Dispatchers.IO) {
            settingsRepository?.saveWakeEnabled(on)
            settingsRepository?.saveUserMuted(!on)
        }
        _wakeWordOn.value = on
        Log.i(TAG, "setWakeWordEnabled: on=$on")

        if (on) {
            wakeOverlayManager?.checkAndRequestPermission()
            if (isLiveModeEnabled) {
                stopLiveSession()
            }
            transitionToStandby()
        } else {
            detector?.stopListening()
            if (!isLiveModeEnabled) {
                transitionToMuted(fromUserAction = true)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val isUserMuted = userMutedSetting
        val isWakeEnabled = wakeEnabledSetting

        if (intent?.action == ACTION_STOP) {
            transitionToMuted(fromUserAction = false)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        // FGS promotion is mandatory before any recording/notification work. If it fails, stop
        // cleanly instead of continuing as a non-foreground service.
        if (!startForegroundNotification()) return START_NOT_STICKY

        when (intent?.action) {
            ACTION_START -> {
                if (isUserMuted || !isWakeEnabled) {
                    transitionToMuted(fromUserAction = false)
                } else {
                    _wakeWordOn.value = !isLiveModeEnabled
                    transitionToStandby()
                }
            }
            ACTION_TOGGLE_WAKE -> {
                val newWake = !_wakeWordOn.value
                setWakeWordEnabled(newWake)
            }
            ACTION_TOGGLE_LIVE_MODE -> {
                isLiveModeEnabled = !isLiveModeEnabled
                if (isLiveModeEnabled) {
                    _wakeWordOn.value = false
                    detector?.stopListening()
                    startLiveSession()
                } else {
                    stopLiveSession()
                }
            }
            ACTION_TOGGLE_MUTE -> {
                if (_state.value is JarvisState.Muted) {
                    userMutedSetting = false
                    scope.launch(Dispatchers.IO) {
                        settingsRepository?.saveUserMuted(false)
                    }
                    setWakeWordEnabled(true)
                } else {
                    transitionToMuted(fromUserAction = true)
                }
            }
            ACTION_SPEAK -> {
                val speakText = intent.getStringExtra(EXTRA_SPEAK_TEXT) ?: ""
                if (speakText.isNotBlank()) {
                    transitionToSpeaking(speakText)
                }
            }
            ACTION_SPEAK_PROACTIVE -> {
                val proactiveText = intent.getStringExtra(EXTRA_PROACTIVE_TEXT) ?: ""
                if (proactiveText.isNotBlank()) {
                    speakProactiveMessage(proactiveText)
                }
            }
            ACTION_FACE_VERIFY_RESULT -> {
                val verified = intent.getBooleanExtra(EXTRA_FACE_VERIFIED, false)
                val method = intent.getStringExtra(EXTRA_FACE_METHOD) ?: "FACE"
                val detectedMs = intent.getLongExtra(EXTRA_FACE_DETECTED_MS, System.currentTimeMillis())
                val faceOwnerId = intent.getIntExtra(EXTRA_FACE_OWNER_ID, 1).coerceIn(1, 2)
                val faceOwnerLabel = intent.getStringExtra(EXTRA_FACE_OWNER_LABEL)?.ifBlank { null }
                    ?: "Hồ sơ $faceOwnerId"
                Log.i(TAG, "FACE_VERIFY_RESULT verified=$verified ownerId=$faceOwnerId label=$faceOwnerLabel method=$method detectedMs=$detectedMs")
                if (verified) {
                    lastSpeakerName = "$faceOwnerLabel ($method)"
                    grantOwnerSession(
                        ownerId = faceOwnerId,
                        source = WakeSource.WAKE_WORD,
                        grantedByTrustedBt = false
                    )
                    scheduleOwnerNotificationRefresh()
                    triggerHapticFeedback(HapticPattern.TICK)
                    playVerifyTone(passed = true)
                } else {
                    revokeOwnerSession("face_verify_failed")
                }
                updateNotificationContent(_state.value)
                mainHandler.postDelayed({
                    transitionToListening(detectedMs)
                }, 80L)
            }
            else -> {
                if (isUserMuted || !isWakeEnabled) {
                    transitionToMuted(fromUserAction = false)
                } else {
                    transitionToStandby()
                }
            }
        }
        return if (wakeEnabledSetting) START_STICKY else START_NOT_STICKY
    }

    private fun startLiveSession() {
        // Stop wake word detectors to release the microphone for Live bidi-streaming
        liveFallbackInProgress = false
        detector?.stopListening()

        if (audioPipeline == null) {
            audioPipeline = AudioPipeline()
            audioPipeline?.start()
        }

        val liveOwnerId = getVerifiedOwnerId()
        val livePersona = PersonaContext(
            ownerId = liveOwnerId,
            speakerName = lastSpeakerName,
            isOwner = liveOwnerId != null,
            channel = PersonaChannel.LIVE,
            speakerLabel = lastSpeakerLabel,
            estimatedGender = lastVoiceTrait?.gender?.name,
            speechEnergy = lastVoiceTrait?.energyLevel?.name
        )
        if (geminiLiveEngine == null) {
            geminiLiveEngine = GeminiLiveEngine(
                context = this,
                personaContext = livePersona
            )
        }

        geminiLiveEngine?.connect(object : GeminiLiveEngine.Listener {
            override fun onLiveSessionStarted() {
                Log.i(TAG, "Gemini Live mode session started")
                updateState(JarvisState.Thinking(prompt = "Gemini Live Mode Active"))
                audioPipeline?.let { pipeline ->
                    geminiLiveEngine?.startPcmStreaming(pipeline)
                }
            }

            override fun onLiveAudioChunkReceived(audioData: ByteArray) {
                updateState(JarvisState.Speaking(text = "Gemini Live Speaking..."))
            }

            override fun onLiveTextReceived(text: String) {
                Log.i(TAG, "Gemini Live text received (chars=${text.length})")
            }

            override fun onLiveToolCallReceived(callId: String, toolName: String, args: JSONObject) {
                scope.launch(Dispatchers.IO) {
                    val liveOwnerId = getVerifiedOwnerId()
                    if (toolName == "end_conversation") {
                        val livePersona = PersonaContext(
                            ownerId = liveOwnerId,
                            speakerName = lastSpeakerName,
                            isOwner = liveOwnerId != null,
                            channel = PersonaChannel.LIVE,
                            speakerLabel = lastSpeakerLabel,
                            estimatedGender = lastVoiceTrait?.gender?.name,
                            speechEnergy = lastVoiceTrait?.energyLevel?.name
                        )
                        val hour = java.time.ZonedDateTime.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).hour
                        val farewell = VoicePersona.resolveFarewell(livePersona, hour)
                        geminiLiveEngine?.sendToolResponse(
                            callId,
                            JSONObject().put("status", "ending").put("farewell", farewell)
                        )
                        mainHandler.postDelayed({
                            stopLiveSession()
                            isLiveModeEnabled = false
                            transitionToStandby()
                        }, 1200L)
                        return@launch
                    }
                    val task = args.optString("task", args.toString())
                    val liveOwnerVerifiedAt = getOwnerVerifiedAtElapsedMs()
                    val responseJson = try {
                        val reply = withTimeout(90_000L) {
                            brain?.ask(
                                UserInput(
                                    text = task,
                                    speakerScore = lastSpeakerVerifyScore,
                                    isOwner = liveOwnerId != null,
                                    ownerId = liveOwnerId,
                                    source = "LIVE",
                                    ownerVerifiedAtElapsedMs = liveOwnerVerifiedAt
                                )
                            )
                        }
                        if (reply?.endSession == true) {
                            mainHandler.postDelayed({
                                stopLiveSession()
                                isLiveModeEnabled = false
                                transitionToStandby()
                            }, 1200L)
                        }
                        JSONObject().put("reply", reply?.spokenText ?: reply?.text ?: "Đã thực thi tác vụ.")
                    } catch (e: TimeoutCancellationException) {
                        Log.w(TAG, "Live tool call timed out after 90000ms")
                        JSONObject().put("error", "Hệ thống phản hồi quá chậm, xin thử lại.")
                    } catch (e: Exception) {
                        Log.e(TAG, "Live tool call error: ${e.message}", e)
                        JSONObject().put("error", "Không thể thực thi tác vụ lúc này.")
                    }
                    geminiLiveEngine?.sendToolResponse(callId, responseJson)
                }
            }

            override fun onLiveError(message: String) {
                Log.e(TAG, "Gemini Live Error: $message -> falling back to standard REST voice mode")
                liveFallbackInProgress = true
                isLiveModeEnabled = false
                geminiLiveEngine?.disconnect()
                geminiLiveEngine = null
                audioPipeline?.stop()
                liveFallbackUntilElapsedMs = SystemClock.elapsedRealtime() + 30_000L
                _wakeWordOn.value = true
                mainHandler.post {
                    transitionToListening(System.currentTimeMillis())
                }
            }

            override fun onLiveSessionEnded() {
                Log.i(TAG, "Gemini Live session ended")
                isLiveModeEnabled = false
                if (liveFallbackInProgress) {
                    liveFallbackInProgress = false
                    return
                }
                transitionToStandby()
            }
        })
    }

    private fun stopLiveSession() {
        isLiveModeEnabled = false
        geminiLiveEngine?.disconnect()
        geminiLiveEngine = null // <--- THÊM DÒNG NÀY ĐỂ GIẢI PHÓNG BỘ NHỚ

        // Dừng AudioPipeline để nhả Mic hoàn toàn
        audioPipeline?.stop()

        if (!_wakeWordOn.value) {
            transitionToMuted()
        } else {
            transitionToStandby()
        }
    }

    override fun onBind(intent: Intent?): IBinder = binder

    private fun updateState(newState: JarvisState) {
        val prevState = _state.value
        _state.value = newState
        // Avoid hammering NotificationManager on every STT partial update (causes main-thread jank)
        if (!(prevState is JarvisState.Listening && newState is JarvisState.Listening)) {
            updateNotificationContent(newState)
        }
        wakeOverlayManager?.updateState(
            state = newState,
            isVerifying = isVerifyingSpeaker,
            isOwnerActive = isOwnerSessionAuthenticated(),
            localLlmActive = _isLocalLlmActive.value
        )
    }

    /**
     * STANDBY: Trạng thái chờ từ khóa (Standby)
     * Kích hoạt AudioPipeline, OpenWakeWordDetector & ClapDetector để lắng nghe từ khóa "Jarvis" hoặc tiếng vỗ tay.
     * Lưu ý: Nếu đang trong tiến trình phê duyệt giọng nói (awaitingConfirmation hoặc isListeningForConfirmation),
     * giữ nguyên cờ Voice Mode (_isVoiceMode = true) để tránh UI tự động bật Popup.
     */
    private fun transitionToStandby(hapticOnListeningEnd: Boolean = true) {
        val wasListening = _state.value is JarvisState.Listening
        if (!awaitingConfirmation && !isListeningForConfirmation) {
            _isInteractingViaVoice.value = false
            _isVoiceMode.value = false
            _isWaitingForVoiceConfirm.value = false
        }
        if (wasListening && hapticOnListeningEnd) {
            triggerHapticFeedback(HapticPattern.TICK)
        }
        bargeInJob?.cancel()
        bargeInJob = null
        currentThinkingRequestId = 0L
        thinkingJob?.cancel()
        thinkingJob = null
        listeningSetupJob?.cancel()
        cancelTimeouts()
        isSentenceStreamingActive = false
        pendingSentenceQueue.clear()
        endSessionAfterSpeech = false
        activeErrorSpeech = false
        _audioLevel.value = 0f
        audioRouteManager?.applyForState(AudioRouteState.STANDBY)
        audioFocusManager?.abandonFocus()
        resumeExternalMediaIfPaused()
        tts?.stop()
        sttEngine?.stopListening()
        silentKeeper?.start()

        if ((!_wakeWordOn.value || isGuestModeEnabled) && !isLiveModeEnabled) {
            detector?.stopListening()
            audioPipeline?.release()
            audioPipeline = null
            updateState(if (_wakeWordOn.value) JarvisState.Standby else JarvisState.Muted)
            return
        }

        var pipeline = audioPipeline
        if (pipeline == null) {
            pipeline = AudioPipeline()
            audioPipeline = pipeline
        }

        val startPipelineAndDetectors = {
            if (!_wakeWordOn.value && !isLiveModeEnabled) {
                updateState(JarvisState.Muted)
            } else {
                if (!pipeline.isRunning()) {
                    pipeline.start()
                }
                updateState(JarvisState.Standby)
                Log.i(TAG, "STANDBY_CHECK wakeWordOn=${_wakeWordOn.value} isGuestMode=$isGuestModeEnabled detectorNull=${detector == null} pipelineRunning=${pipeline.isRunning()}")

                if (_wakeWordOn.value && !isGuestModeEnabled) {
                    detector?.startListening(pipeline, object : WakeWordDetector.Listener {
                        override fun onWakeWordDetected(detectedTimestampMs: Long, keywordStartTimestampMs: Long) {
                            if (isGuestModeEnabled) return

                            // Speech/Energy Gate check
                            val startTimeMs = keywordStartTimestampMs.coerceAtLeast(detectedTimestampMs - 1200L)
                            val preRollChunks = audioPipeline?.readPcmSince(startTimeMs).orEmpty()
                            val noiseFloor = audioPipeline?.getNoiseFloorRms() ?: 50.0
                            val speechCheck = AudioUtils.hasSpeechEnergy(
                                chunks = preRollChunks,
                                noiseFloorRms = noiseFloor,
                                // Require clearer speech energy above ambient floor to reduce distant TV/chatter wakes.
                                minRmsThreshold = 140.0,
                                minSpeechFrames = 2,
                                minSpeechDurationMs = 40L
                            )

                            if (!speechCheck.hasSpeech) {
                                Log.w(TAG, "WAKE rejected: low speech energy rms=${speechCheck.maxRms} speechFrames=${speechCheck.speechFrameCount} noiseFloor=${speechCheck.noiseFloorRms}")
                                return
                            }

                            val score = _kwsScore.value ?: 0f
                            Log.i(TAG, "WAKE source=WAKE_WORD score=$score at timestamp=$detectedTimestampMs (start=$keywordStartTimestampMs)")
                            transitionToHandoff(detectedTimestampMs, keywordStartTimestampMs, source = "WAKE_WORD", score = score)
                        }

                        override fun onError(message: String) {
                            Log.e(TAG, "Wake word detector error: $message")
                        }
                    })
                }
            }
        }

        if (!pipeline.isRunning()) {
            // Chỉ cập nhật Standby nếu không phải đang chờ xác nhận
            if (!awaitingConfirmation && !isListeningForConfirmation) {
                updateState(JarvisState.Standby)
            }
            mainHandler.postDelayed({
                if (_state.value is JarvisState.Standby) {
                    startPipelineAndDetectors()
                }
            }, 200L)
        } else {
            startPipelineAndDetectors()
        }
    }

    /**
     * BƯỚC 1: Kích hoạt luồng thoại thủ công từ nút Mic trên giao diện UI.
     * Tái sử dụng luồng transitionToHandoff() để đồng nhất quản lý Microphone,
     * xác minh giọng nói và duy trì trạng thái phiên thoại chung với JarvisService.
     */
    fun startManualVoiceInteraction() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { startManualVoiceInteraction() }
            return
        }
        if (_state.value is JarvisState.Listening) return
        _isVoiceMode.value = true
        _isInteractingViaVoice.value = true
        val now = System.currentTimeMillis()
        if (_state.value !is JarvisState.Standby) {
            Log.i(TAG, "UI_MIC pressed while in ${_state.value::class.simpleName} -> interrupting and starting listening")
            cancelTimeouts()
            listeningSetupJob?.cancel()
            tts?.stop()
            sttEngine?.stopListening()
            if (isLiveModeEnabled || geminiLiveEngine != null) {
                liveFallbackInProgress = true
                isLiveModeEnabled = false
                geminiLiveEngine?.disconnect()
                geminiLiveEngine = null
            }
            detector?.stopListening()
            try {
                audioPipeline?.stop()
            } catch (_: Exception) {}
            _state.value = JarvisState.Standby
        }
        transitionToHandoff(
            detectedMs = now,
            keywordStartMs = (now - 1000L).coerceAtLeast(0L),
            source = "UI_MIC",
            score = 1.0f
        )
    }

    /**
     * Dừng phát âm TTS hoặc dừng thu âm STT hiện tại khi bấm nút Mic trên UI.
     */
    fun stopSpeakingOrListening() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { stopSpeakingOrListening() }
            return
        }
        sttEngine?.stopListening()
        tts?.stop()
        transitionToStandby()
    }

    /**
     * HANDOFF: Trạng thái phát hiện từ khóa (Handoff)
     * Đặt cờ Voice Mode (_isVoiceMode = true), dừng detector thu âm Wake Word để chuẩn bị nhường Microphone cho STT.
     */
    fun transitionToHandoff(
        detectedMs: Long,
        keywordStartMs: Long,
        source: String = WakeSource.WAKE_WORD.name,
        score: Float = 0f
    ) {
        transitionToHandoff(
            detectedMs = detectedMs,
            keywordStartMs = keywordStartMs,
            wakeSource = WakeSource.fromString(source),
            score = score
        )
    }

    fun transitionToHandoff(
        detectedMs: Long,
        keywordStartMs: Long,
        wakeSource: WakeSource,
        score: Float = 0f
    ) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { transitionToHandoff(detectedMs, keywordStartMs, wakeSource, score) }
            return
        }

        if (_state.value !is JarvisState.Standby) return

        listeningSetupJob?.cancel()
        audioRouteManager?.applyForState(AudioRouteState.STANDBY)
        _isVoiceMode.value = true
        detector?.stopListening()
        try {
            audioPipeline?.stop()
        } catch (e: Exception) {}

        if (wakeSource == WakeSource.WAKE_WORD) {
            // Do not surface Handoff/haptic to the user until speaker verification succeeds.
            // A rejected/inconclusive OWW hit during wind or TikTok/YouTube playback otherwise
            // flashes the wake overlay and ticks even though no listening session starts.
            _state.value = JarvisState.Handoff
            updateNotificationContent(JarvisState.Handoff)
        } else {
            updateState(JarvisState.Handoff)
            triggerHapticFeedback(HapticPattern.TICK)
        }

        scope.launch {
            lastSpeakerSource = wakeSource.name
            if (wakeSource == WakeSource.WAKE_WORD) {
                val trustedBt = com.jarvis.mobile.security.TrustedBluetoothHelper
                    .getConnectedTrustedDeviceName(this@JarvisService)
                if (trustedBt != null) {
                    isVerifyingSpeaker = false
                    lastSpeakerName = "Tai nghe ($trustedBt)"
                    grantOwnerSession(
                        ownerId = 1,
                        source = wakeSource,
                        grantedByTrustedBt = true
                    )
                    scheduleOwnerNotificationRefresh()
                    triggerHapticFeedback(HapticPattern.TICK)
                    playVerifyTone(passed = true)
                    updateNotificationContent(JarvisState.Handoff)
                    Log.i(TAG, "OWNER_TRUSTED_BT device=$trustedBt -> skipping face popup & starting listening")
                    mainHandler.postDelayed({ transitionToListening(detectedMs) }, 80L)
                    return@launch
                }

                if (isOwnerSessionAuthenticated()) {
                    isVerifyingSpeaker = false
                    touchOwnerSession()
                    scheduleOwnerNotificationRefresh()
                    updateNotificationContent(JarvisState.Handoff)
                    triggerHapticFeedback(HapticPattern.TICK)
                    Log.i(TAG, "OWNER_SESSION_ACTIVE -> extending sliding window & starting listening")
                    mainHandler.postDelayed({ transitionToListening(detectedMs) }, 80L)
                    return@launch
                }
            }

            if (!wakeSource.allowsSpeakerVerification()) {
                // Non-speech triggers (CLAP / MEDIA_BUTTON / UNKNOWN) NEVER call verifySpeaker()
                // and NEVER grant or extend an owner session.
                isVerifyingSpeaker = false
                lastSpeakerVerifyScore = 0f
                lastSpeakerIsOwner = false
                lastSpeakerOwnerId = null
                lastSpeakerName = null
                cancelOwnerNotificationRefresh()
                updateNotificationContent(_state.value)
                Log.i(TAG, "VERIFY skipped source=${wakeSource.name} decision=PUBLIC_ONLY reason=SKIPPED_NON_SPEECH_SOURCE triggerTimestamp=$detectedMs")
            } else {
                isVerifyingSpeaker = true
                updateNotificationContent(JarvisState.Handoff)
                val startTime = System.currentTimeMillis()
                val preRollChunks = audioPipeline?.readPcmSince(keywordStartMs).orEmpty()

                // Stage 2: offline Whisper keyword confirmation (runs when a real model is installed).
                val keywordResult = wakeKeywordVerifier?.verify(preRollChunks)
                if (keywordResult != null && keywordResult.modelActive && !keywordResult.accepted) {
                    isVerifyingSpeaker = false
                    Log.i(
                        TAG,
                        "STAGE2 rejected reason=${keywordResult.reason} transcript='${keywordResult.transcript}' -> silent return to Standby"
                    )
                    mainHandler.post {
                        if (_state.value is JarvisState.Handoff) transitionToStandby(hapticOnListeningEnd = false)
                    }
                    return@launch
                }

                // Stage 3: CAM++ + ECAPA-TDNN speaker ensemble + ReplaySpoof verification.
                val result = verifier?.verifySpeaker(preRollChunks, detectedMs)
                val verifyTimeMs = System.currentTimeMillis() - startTime
                isVerifyingSpeaker = false

                val verifyScore = result?.similarityScore ?: 0f
                val threshold = result?.appliedThreshold ?: ONNXSpeakerVerifier.DEFAULT_OWNER_THRESHOLD
                val noiseFloor = result?.noiseFloorRms ?: 0.0
                val isOwner = result?.isOwner ?: false // Fail-closed
                val ownerId = result?.ownerId
                val ownerName = result?.speakerName ?: (if (isOwner && ownerId != null) "Hồ sơ $ownerId" else "Khách")
                val verifyReason = result?.reason?.name ?: "NULL_RESULT"
                val ownerLogInfo = if (isOwner && ownerId != null) "owner=$ownerName (id=$ownerId)" else "owner=Người lạ"
                Log.i(
                    TAG,
                    "VERIFY source=${wakeSource.name} score=$verifyScore threshold=$threshold noiseFloor=$noiseFloor time=${verifyTimeMs}ms " +
                        "decision=${if (isOwner) "ALLOW" else "PUBLIC_ONLY"} $ownerLogInfo triggerTimestamp=$detectedMs reason=$verifyReason " +
                        "bytes=${result?.audioBytes ?: 0} lenMs=${result?.audioDurationMs ?: 0L} maxRms=${result?.maxRms ?: 0.0} " +
                        "voicedRatio=${result?.voicedRatio ?: 0.0} snrDb=${result?.snrDb ?: 0.0} " +
                        "speechFrames=${result?.speechFrameCount ?: 0} activeFrames=${result?.activeFrameCount ?: 0} " +
                        "templates=${result?.templateCount ?: 0} compatibleTemplates=${result?.compatibleTemplateCount ?: 0} " +
                        "skippedTemplates=${result?.skippedTemplateCount ?: 0} backend=${result?.backend ?: "null"} dim=${result?.embeddingDimension ?: 0}"
                )

                // A gate failure/null/timeout is INCONCLUSIVE: it is not evidence that a different
                // person spoke. Keep an existing owner session intact, do not open STT, and do not
                // emit failure TTS/haptic; this is the upstream brake for the wind false-wake loop.
                val inconclusive = result == null ||
                    result.reason == VerificationReason.TOO_SHORT ||
                    result.reason == VerificationReason.WIND ||
                    result.reason == VerificationReason.RMS_LOW ||
                    result.reason == VerificationReason.VOICED_RATIO_LOW ||
                    result.reason == VerificationReason.SNR_LOW ||
                    result.reason == VerificationReason.REPLAY_SUSPECT ||
                    result.reason == VerificationReason.TIMEOUT
                if (inconclusive) {
                    Log.w(TAG, "VERIFY inconclusive reason=$verifyReason -> no STT, no session downgrade")
                    mainHandler.post {
                        if (_state.value is JarvisState.Handoff) transitionToStandby(hapticOnListeningEnd = false)
                    }
                    return@launch
                }

                lastSpeakerVerifyScore = verifyScore
                lastSpeakerName = ownerName
                lastSpeakerLabel = if (isOwner && ownerId != null) "OWNER_$ownerId" else "GUEST"
                lastVoiceTrait = runCatching {
                    val totalSize = preRollChunks.sumOf { it.size }
                    if (totalSize > 0) {
                        val mergedPcm = ByteArray(totalSize)
                        var offset = 0
                        for (chunk in preRollChunks) {
                            chunk.copyInto(mergedPcm, destinationOffset = offset)
                            offset += chunk.size
                        }
                        VoiceTraitAnalyzer.analyze(mergedPcm)
                    } else null
                }.getOrNull()
                lastVoiceTrait?.let { trait ->
                    Log.i(
                        TAG,
                        "VOICE_TRAIT label=$lastSpeakerLabel gender=${trait.gender} conf=${"%.2f".format(trait.confidence)} " +
                            "pitchHz=${"%.1f".format(trait.estimatedPitchHz)} energy=${trait.energyLevel} voicedFrames=${trait.voicedFrameCount}"
                    )
                }
                if (isOwner && ownerId != null) {
                    grantOwnerSession(
                        ownerId = ownerId,
                        source = wakeSource,
                        grantedByTrustedBt = false
                    )
                    triggerHapticFeedback(HapticPattern.TICK)
                    playVerifyTone(passed = true)
                    scheduleOwnerNotificationRefresh()
                } else {
                    revokeOwnerSession("speaker_verify_rejected")
                    if (wakeSource == WakeSource.WAKE_WORD) {
                        // Silently reject non-owner / false wake triggers and return to Standby
                        // without haptic, tone, FaceVerify popup, or PUBLIC listening fallback.
                        updateNotificationContent(_state.value)
                        Log.i(TAG, "VERIFY non-owner for WAKE_WORD (score=$verifyScore reason=$verifyReason) -> silent return to Standby")
                        mainHandler.post {
                            if (_state.value is JarvisState.Handoff) {
                                transitionToStandby(hapticOnListeningEnd = false)
                            }
                        }
                        return@launch
                    }
                    triggerHapticFeedback(HapticPattern.DOUBLE_PULSE)
                    playVerifyTone(passed = false)
                }
                updateNotificationContent(_state.value)
            }

            // Default voice path: try Gemini 3.8 Live Extended Thinking first (unlimited RPM/RPD, 65K TPM).
            // If Live fails or is cooling down, onLiveError automatically falls back to REST (Gemma 4 31B -> Flash-Lite -> Local).
            val shouldUseLive = preferLiveMode &&
                BuildConfig.GEMINI_API_KEY.isNotBlank() &&
                SystemClock.elapsedRealtime() >= liveFallbackUntilElapsedMs
            if (shouldUseLive) {
                isLiveModeEnabled = true
                mainHandler.postDelayed({
                    startLiveSession()
                }, 100L)
            } else {
                mainHandler.postDelayed({
                    transitionToListening(detectedMs)
                }, 100L)
            }
        }
    }

    /**
     * LUỒNG MIC & LẮNG NGHE (LISTENING):
     * 1. Nhả AudioPipeline của Wake Word (dừng thu âm PCM) để giải phóng phần cứng Microphone hoàn toàn cho SpeechRecognizer.
     * 2. BƯỚC 2 (Giải quyết Lỗi Code 11): Tạm dừng 300ms cho Android AudioFlinger giải phóng hoàn toàn tài nguyên phần cứng Mic.
     * 3. Bật SttEngine (SpeechRecognizer) lắng nghe câu lệnh nói hoặc câu trả lời "Đồng ý" / "Hủy".
     */
    private fun transitionToListening(startTimestampMs: Long) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            Log.w(TAG, "A6: RECORD_AUDIO not granted; aborting transitionToListening")
            handleVoiceError(
                hudMessage = "Chưa được cấp quyền microphone",
                speakText = "Chưa được cấp quyền microphone."
            )
            return
        }

        cancelTimeouts()
        listeningSetupJob?.cancel()

        // 1. Nhả AudioPipeline và WakeWord Detectors để giải phóng phần cứng Mic cho SpeechRecognizer
        try {
            Log.i(TAG, "Releasing AudioPipeline before STT: exists=${audioPipeline != null}, isRunning=${audioPipeline?.isRunning() == true}")
            detector?.stopListening()
            audioPipeline?.stop()
            audioPipeline?.release()
            audioPipeline = null
        } catch (e: Exception) {
            Log.w(TAG, "Lỗi nhả AudioPipeline trước khi bật STT: ${e.message}")
        }

        // Exclusive transient focus is the Android-recommended mode for speech recognition: it
        // pauses YouTube/TikTok instead of ducking them underneath the microphone.
        pauseExternalMediaForListening()
        val listeningFocusGranted = audioFocusManager?.requestFocus(
            focusGain = AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE
        ) == true
        Log.i(TAG, "Listening audio focus (transient exclusive) granted=$listeningFocusGranted")
        _isInteractingViaVoice.value = true
        _isVoiceMode.value = true
        _isWaitingForVoiceConfirm.value = isListeningForConfirmation
        updateState(JarvisState.Listening(partialText = ""))
        Log.i(TAG, "STT start: listening session initiated (confirmMode=$isListeningForConfirmation triggerTimestamp=$startTimestampMs)")

        listeningSessionId = ++listeningSessionSeq
        finalizedListeningSessionId = -1L
        val activeSessionId = listeningSessionId
        val inFollowUp = isFollowUpListening && !isListeningForConfirmation
        val timeoutMs = when {
            isListeningForConfirmation -> 20_000L
            inFollowUp -> 4_500L
            else -> TIMEOUT_LISTENING_NO_SPEECH_MS
        }
        armListeningTimeout("initial_no_speech", timeoutMs, startTimestampMs) {
            Log.w(TAG, "STT error: Speech timeout (${timeoutMs / 1000}s no speech heard) timer=initial_no_speech followUp=$inFollowUp triggerTimestamp=$startTimestampMs")
            _audioLevel.value = 0f
            if (isListeningForConfirmation) {
                onConfirmationTimeout()
            } else if (inFollowUp) {
                // Silent return to Standby after follow-up window expires (no error TTS).
                isFollowUpListening = false
                followUpTurnCount = 0
                transitionToStandby(hapticOnListeningEnd = false)
            } else {
                val title = VoicePersona.resolveOwnerTitle(getVerifiedOwnerId(), lastSpeakerName)
                handleVoiceError(
                    hudMessage = "Môi trường ồn hoặc không nghe rõ (${timeoutMs / 1000}s)",
                    speakText = "Thưa ${title}, môi trường xung quanh khá ồn nên tôi chưa nghe rõ câu lệnh. Ngài vui lòng thử lại nhé."
                )
            }
        }

        listeningSetupJob = scope.launch {
            val routeManager = audioRouteManager ?: AudioRouteManager.getInstance(this@JarvisService).also {
                audioRouteManager = it
            }
            val routeState = routeManager.resolveListeningState()
            routeManager.applyForState(routeState)
            val scoReady = if (routeState == AudioRouteState.LISTENING_BT) {
                val ok = routeManager.awaitScoReady(1200L)
                Log.i(TAG, "SCO ready after await: $ok")
                ok
            } else {
                true
            }

            if (!scoReady && routeState == AudioRouteState.LISTENING_BT) {
                Log.w(TAG, "A7: SCO not ready in 1200ms. Falling back to LISTENING_PHONE (clear SCO intent).")
                routeManager.applyForState(AudioRouteState.LISTENING_PHONE)
            }

            if (_state.value is JarvisState.Listening) {
                if (audioPipeline != null) {
                    Log.w(TAG, "audioPipeline was still non-null before STT start (isRunning=${audioPipeline?.isRunning()}); stopping and releasing.")
                    runCatching {
                        audioPipeline?.stop()
                        audioPipeline?.release()
                    }
                    audioPipeline = null
                } else {
                    Log.i(TAG, "AudioPipeline confirmed stopped and released before sttEngine.startListening()")
                }
                val pipeline = AudioPipeline()
                sttEngine?.startListening(pipeline, startTimestampMs, object : SttEngine.Listener {
                    override fun onReady() {
                        Log.i(TAG, "STT ready")
                    }

                    override fun onBeginningOfSpeech() {
                        if (activeSessionId != listeningSessionId || finalizedListeningSessionId == activeSessionId) return
                        Log.i(TAG, "STT onBeginningOfSpeech: speech started by user. Resetting initial timeout timer. triggerTimestamp=$startTimestampMs")
                        armListeningTimeout("awaiting_final_after_speech", 5000L, startTimestampMs) {
                            if (activeSessionId != listeningSessionId || finalizedListeningSessionId == activeSessionId) return@armListeningTimeout
                            finalizedListeningSessionId = activeSessionId
                            Log.w(TAG, "STT error: Speech started but no final result (5s) timer=awaiting_final_after_speech triggerTimestamp=$startTimestampMs")
                            _audioLevel.value = 0f
                            if (isListeningForConfirmation) {
                                onConfirmationTimeout()
                            } else {
                                val title = VoicePersona.resolveOwnerTitle(getVerifiedOwnerId(), lastSpeakerName)
                                handleVoiceError(
                                    hudMessage = "Không nhận được kết quả nhận dạng",
                                    speakText = "Thưa ${title}, tôi đã nghe thấy giọng nói nhưng chưa nhận được câu lệnh, vui lòng thử lại."
                                )
                            }
                        }
                    }

                    override fun onLevel(level: Float) {
                        if (activeSessionId != listeningSessionId || finalizedListeningSessionId == activeSessionId) return
                        _audioLevel.value = level
                        wakeOverlayManager?.updateAudioLevel(level)
                    }

                    override fun onPartialResult(text: String) {
                        if (activeSessionId != listeningSessionId || finalizedListeningSessionId == activeSessionId) return
                        Log.d(TAG, "STT partial result received (chars=${text.length}): '$text'")
                        if (_state.value is JarvisState.Listening) {
                            updateState(JarvisState.Listening(partialText = text))
                        }
                        if (text.isNotBlank()) {
                            armListeningTimeout("post_partial_finalize", 2000L, startTimestampMs) {
                                if (activeSessionId != listeningSessionId || finalizedListeningSessionId == activeSessionId) return@armListeningTimeout
                                finalizedListeningSessionId = activeSessionId
                                _audioLevel.value = 0f
                                runCatching { sttEngine?.stopListening() }
                                Log.i(TAG, "STT post-partial 2.0s silence elapsed -> auto-finalizing partial text: '$text' timer=post_partial triggerTimestamp=$startTimestampMs sessionId=$activeSessionId")
                                scope.launch {
                                    val corrected = runCatching { vocabularyCorrector.correct(text.trim()) }.getOrDefault(text.trim())
                                    if (activeSessionId != listeningSessionId) return@launch
                                    if (isListeningForConfirmation) {
                                        onConfirmationResult(corrected)
                                    } else if (isEmergencyStopCommand(corrected)) {
                                        handleEmergencyStopCommand(corrected)
                                    } else if (isSleepCommand(corrected)) {
                                        handleSleepCommand(corrected)
                                    } else {
                                        transitionToThinking(corrected)
                                    }
                                }
                            }
                        }
                    }

                    override fun onEndOfSpeech() {
                        if (activeSessionId != listeningSessionId || finalizedListeningSessionId == activeSessionId) return
                        LatencyTracer.startTurn()
                        Log.i(TAG, "STT endOfSpeech triggerTimestamp=$startTimestampMs timerActive=${listeningTimeoutRunnable != null}")
                        _audioLevel.value = 0f
                        armListeningTimeout("awaiting_final_after_eos", 5000L, startTimestampMs) {
                            if (activeSessionId != listeningSessionId || finalizedListeningSessionId == activeSessionId) return@armListeningTimeout
                            finalizedListeningSessionId = activeSessionId
                            Log.w(TAG, "STT error: No final result after endOfSpeech (5s) timer=awaiting_final_after_eos triggerTimestamp=$startTimestampMs")
                            _audioLevel.value = 0f
                            if (isListeningForConfirmation) {
                                onConfirmationTimeout()
                            } else {
                                handleVoiceError(
                                    hudMessage = "Không nhận được kết quả nhận dạng",
                                    speakText = "Tôi chưa nhận được kết quả nhận dạng giọng nói, vui lòng thử lại."
                                )
                            }
                        }
                    }

                    override fun onFinalResult(text: String) {
                        if (activeSessionId != listeningSessionId || finalizedListeningSessionId == activeSessionId) {
                            Log.i(TAG, "STT ignoring duplicate/late onFinalResult for sessionId=$activeSessionId")
                            return
                        }
                        finalizedListeningSessionId = activeSessionId
                        cancelListeningTimeout()
                        runCatching { sttEngine?.stopListening() }
                        Log.i(TAG, "STT final result raw: '$text'")
                        val cleanText = text.trim()
                        if (cleanText.isBlank()) {
                            if (isListeningForConfirmation) {
                                onConfirmationTimeout()
                            } else {
                                val title = VoicePersona.resolveOwnerTitle(getVerifiedOwnerId(), lastSpeakerName)
                                handleVoiceError(
                                    hudMessage = "Không nhận diện được nội dung",
                                    speakText = "Thưa ${title}, tôi không nghe thấy câu lệnh."
                                )
                            }
                            return
                        }

                        scope.launch {
                            val startCorrectionTime = System.currentTimeMillis()
                            val vocabCorrected = runCatching { vocabularyCorrector.correct(cleanText) }.getOrDefault(cleanText)
                            val correctedText = when {
                                isListeningForConfirmation -> vocabCorrected
                                vocabCorrected.length < 5 -> vocabCorrected
                                isUserConfirming(vocabCorrected) || isUserRejecting(vocabCorrected) -> vocabCorrected
                                else -> runCatching {
                                    val currentBrain = brain
                                    if (currentBrain != null) {
                                        // Use detached async + await so a blocking HTTP/LLM call inside
                                        // correctSttErrors() can never stall Listening past 1.5s.
                                        val deferred = scope.async(Dispatchers.IO) {
                                            runCatching { currentBrain.correctSttErrors(vocabCorrected) }.getOrNull() ?: vocabCorrected
                                        }
                                        withTimeoutOrNull(1500L) { deferred.await() } ?: run {
                                            deferred.cancel()
                                            vocabCorrected
                                        }
                                    } else {
                                        vocabCorrected
                                    }
                                }.getOrNull() ?: vocabCorrected
                            }.ifBlank { vocabCorrected }

                            if (activeSessionId != listeningSessionId) return@launch
                            val duration = System.currentTimeMillis() - startCorrectionTime
                            Log.i(TAG, "STT correction took ${duration}ms, result: '$correctedText'")

                            if (isListeningForConfirmation) {
                                onConfirmationResult(correctedText)
                            } else if (isEmergencyStopCommand(correctedText)) {
                                handleEmergencyStopCommand(correctedText)
                            } else if (isSleepCommand(correctedText)) {
                                handleSleepCommand(correctedText)
                            } else {
                                transitionToThinking(correctedText)
                            }
                        }
                    }

                    override fun onError(message: String) {
                        if (activeSessionId != listeningSessionId || finalizedListeningSessionId == activeSessionId) return
                        finalizedListeningSessionId = activeSessionId
                        cancelListeningTimeout()
                        Log.e(TAG, "STT error: $message")
                        if (isListeningForConfirmation) {
                            onConfirmationTimeout()
                        } else {
                            handleVoiceError(
                                hudMessage = message,
                                speakText = "Tôi không nghe rõ câu lệnh, vui lòng thử lại."
                            )
                        }
                    }

                    override fun onError(code: Int, message: String) {
                        if (activeSessionId != listeningSessionId || finalizedListeningSessionId == activeSessionId) return
                        finalizedListeningSessionId = activeSessionId
                        cancelListeningTimeout()
                        Log.e(TAG, "STT error: code=$code message=$message")
                        if (isListeningForConfirmation) {
                            onConfirmationTimeout()
                            return
                        }
                        when (code) {
                            android.speech.SpeechRecognizer.ERROR_NO_MATCH,
                            android.speech.SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                                Log.i(TAG, "STT no-match code=$code -> silent re-arm without error TTS")
                                _audioLevel.value = 0f
                                sttEngine?.stopListening()
                                transitionToStandby(hapticOnListeningEnd = false)
                            }
                            android.speech.SpeechRecognizer.ERROR_CLIENT -> {
                                Log.w(TAG, "STT client error code=5 -> reset recognizer and silent re-arm")
                                _audioLevel.value = 0f
                                sttEngine?.stopListening()
                                sttEngine?.resetRecognizer()
                                transitionToStandby(hapticOnListeningEnd = false)
                            }
                            else -> handleVoiceError(
                                hudMessage = message,
                                speakText = "Tôi không nghe rõ câu lệnh, vui lòng thử lại."
                            )
                        }
                    }
                })
            }
        }
    }

    private suspend fun getActiveSessionHistorySynced(): List<ChatMessage> {
        val now = System.currentTimeMillis()
        val repo = chatRepo
        val currentVersion = repo?.sessionVersion?.value ?: -1L
        val timedOut = lastInteractionTimeMs > 0L && (now - lastInteractionTimeMs > SESSION_TIMEOUT_MS)
        if (repo != null && (currentVersion != lastObservedSessionVersion || timedOut || sessionHistory.isEmpty())) {
            val loaded = runCatching {
                repo.getRecentActiveMessages(limit = MAX_HISTORY_MESSAGES, now = now)
            }.getOrNull()
            if (loaded != null) {
                sessionHistory.clear()
                sessionHistory.addAll(loaded)
                lastObservedSessionVersion = currentVersion
            } else if (timedOut) {
                sessionHistory.clear()
            }
        } else if (timedOut) {
            sessionHistory.clear()
        }
        lastInteractionTimeMs = now
        return sessionHistory.toList()
    }

    private fun getActiveSessionHistory(): List<ChatMessage> {
        val now = System.currentTimeMillis()
        if (now - lastInteractionTimeMs > SESSION_TIMEOUT_MS) {
            sessionHistory.clear()
        }
        lastInteractionTimeMs = now
        return sessionHistory.toList()
    }

    private fun recordSessionTurn(prompt: String, replyText: String) {
        val now = System.currentTimeMillis()
        lastInteractionTimeMs = now
        sessionHistory.add(ChatMessage(id = now, fromUser = true, text = prompt, time = now))
        sessionHistory.add(ChatMessage(id = now + 1, fromUser = false, text = replyText, time = now))
        while (sessionHistory.size > MAX_HISTORY_MESSAGES) {
            sessionHistory.removeAt(0)
        }
    }

    private fun clearSessionHistory() {
        sessionHistory.clear()
        lastInteractionTimeMs = 0L
    }

    /**
     * THINKING: Trạng thái xử lý trí tuệ nhân tạo (Thinking)
     * Gửi câu lệnh thoại tới Bộ não (Brain/LLM) và thực thi các công cụ (ToolExecutor).
     */
    private fun transitionToThinking(prompt: String) {
        thinkingJob?.cancel()
        listeningSetupJob?.cancel()
        cancelTimeouts()
        isSentenceStreamingActive = false
        pendingSentenceQueue.clear()
        endSessionAfterSpeech = false
        audioRouteManager?.applyForState(AudioRouteState.THINKING)
        _audioLevel.value = 0f
        try {
            audioPipeline?.stop()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to pause AudioPipeline before Thinking: ${e.message}")
        }
        val initialThinkingStatus = if (ResearchOrchestrator.isResearchIntent(prompt)) "Đang nghiên cứu sâu..." else prompt
        LatencyTracer.mark(LatencyTracer.Milestone.STT_TEXT_READY)
        updateState(JarvisState.Thinking(prompt = initialThinkingStatus))
        playThinkingCue()
        val isOwner = isOwnerSessionAuthenticated()
        Log.i(TAG, "Brain.ask request received (chars=${prompt.length}, isOwner=$isOwner)")

        // THÊM LOGIC KIỂM TRA NGƯỜI LẠ / KHÁCH (Mục 6.1)
        if (!isOwner) {
            val lowerPrompt = prompt.lowercase(Locale.getDefault())
            val isPublicQuery = lowerPrompt.contains("giờ") || lowerPrompt.contains("thời tiết") ||
                    lowerPrompt.contains("ngày mấy") || lowerPrompt.contains("thứ mấy") ||
                    lowerPrompt.contains("ngày") || lowerPrompt.contains("thứ") ||
                    lowerPrompt.contains("pin") || lowerPrompt.contains("giá vàng") ||
                    lowerPrompt.contains("tin tức") || lowerPrompt.contains("hôm nay") ||
                    lowerPrompt.contains("mấy") || lowerPrompt.contains("cộng") ||
                    lowerPrompt.contains("trừ") || lowerPrompt.contains("nhân") ||
                    lowerPrompt.contains("chia") || lowerPrompt.contains("bằng bao nhiêu")

            if (!isPublicQuery) {
                Log.w(TAG, "Blocked guest command (chars=${prompt.length})")
                val now = SystemClock.elapsedRealtime()
                if (now - lastGuestRejectTimeMs > 10_000L) {
                    lastGuestRejectTimeMs = now
                    handleVoiceError(
                        hudMessage = "Từ chối: Cần xác minh danh tính",
                        speakText = "Tính năng này cần xác minh danh tính trước khi thực hiện."
                    )
                } else {
                    cancelTimeouts()
                    transitionToStandby()
                }
                return // Chặn không cho gọi Brain
            }
        }

        val requestId = System.currentTimeMillis()
        currentThinkingRequestId = requestId

        // Setup 90s Thinking Timeout
        thinkingTimeoutRunnable = Runnable {
            if (currentThinkingRequestId == requestId) {
                Log.w(TAG, "Brain.ask error: Timeout (90s)")
                thinkingJob?.cancel()
                thinkingJob = null
                handleVoiceError(
                    hudMessage = "Quá trình nghiên cứu mất quá nhiều thời gian, vui lòng thử lại sau.",
                    speakText = "Quá trình nghiên cứu mất quá nhiều thời gian, vui lòng thử lại sau."
                )
            }
        }
        mainHandler.postDelayed(thinkingTimeoutRunnable!!, TIMEOUT_THINKING_MS)

        thinkingJob = scope.launch {
            try {
                val currentBrain = brain
                val currentHistory = getActiveSessionHistorySynced()

                (currentBrain as? LocalBrain)?.onStatusUpdate = { status ->
                    if (currentThinkingRequestId == requestId) {
                        updateState(JarvisState.Thinking(prompt = status))
                    }
                }

                (currentBrain as? LocalBrain)?.onSentenceChunk = { sentence ->
                    if (currentThinkingRequestId == requestId) {
                        mainHandler.post {
                            if (currentThinkingRequestId == requestId &&
                                (_state.value is JarvisState.Thinking || _state.value is JarvisState.Speaking)
                            ) {
                                enqueueTtsSentence(sentence)
                            }
                        }
                    }
                }

                val reply = if (currentBrain != null) {
                    withTimeout(90_000L) {
                        withContext(Dispatchers.IO) {
                            Log.d("BRAIN_DEBUG", "1. Bắt đầu gọi ask")
                            // Re-sync trusted Bluetooth right before calling brain to avoid transient codec-switch revokes
                            getConnectedTrustedHeadsetName()?.let { trustedName ->
                                syncOwnerSessionWithTrustedHeadset(connected = true, trustedDeviceName = trustedName)
                            }
                            val scopedOwnerId = getVerifiedOwnerId()
                            val speakerStatus = when {
                                ownerGrantedByTrustedBt && scopedOwnerId != null -> "OWNER_TRUSTED_BT"
                                scopedOwnerId != null -> "OWNER_VERIFIED"
                                else -> "PUBLIC_UNKNOWN"
                            }
                            val routeTag = if (audioRouteManager?.isScoActive() == true) "HEADSET" else "PHONE_MIC"
                            val contextNote = "[Ngữ cảnh giọng nói: speaker=$speakerStatus, route=$routeTag, campp=${String.format(java.util.Locale.US, "%.2f", lastSpeakerVerifyScore)}, followUpTurn=$followUpTurnCount]"
                            currentBrain.ask(
                                UserInput(
                                    text = prompt,
                                    history = currentHistory,
                                    speakerScore = lastSpeakerVerifyScore,
                                    isOwner = scopedOwnerId != null,
                                    ownerId = scopedOwnerId,
                                    source = lastSpeakerSource,
                                    channel = "voice",
                                    ownerVerifiedAtElapsedMs = if (scopedOwnerId != null) ownerVerifiedAtElapsedMs else 0L,
                                    speakerContextNote = contextNote
                                )
                            )
                        }
                    }
                } else {
                    null
                }

                if (currentThinkingRequestId != requestId || !isActive) {
                    Log.w(TAG, "Discarding late/canceled brain response for requestId=$requestId")
                    return@launch
                }

                cancelThinkingTimeout()
                val replyText = reply?.text
                val localActive = reply?.isLocalOnly == true
                if (_isLocalLlmActive.value != localActive) {
                    _isLocalLlmActive.value = localActive
                    wakeOverlayManager?.updateLlmMode(localActive)
                }
                Log.i(TAG, "Brain.ask response received (chars=${replyText?.length ?: 0}, llm=${if (localActive) "LOCAL" else "CLOUD"})")

                if (reply?.isError == true) {
                    handleVoiceError(
                        hudMessage = replyText ?: "Không thể kết nối, vui lòng thử lại",
                        speakText = replyText ?: "Không thể kết nối, vui lòng thử lại"
                    )
                    return@launch
                }

                if (reply?.requiresBiometric == true) {
                    Log.i(TAG, "TWO_FACTOR via voice: user must open app for biometric")
                    val biometricText = "Thao tác này yêu cầu xác thực sinh trắc học trên điện thoại. Vui lòng mở ứng dụng để xác thực."
                    _isInteractingViaVoice.value = false
                    _isVoiceMode.value = false
                    _isWaitingForVoiceConfirm.value = false
                    awaitingConfirmation = false
                    _conversationVersion.value += 1

                    try {
                        val openIntent = Intent(this@JarvisService, MainActivity::class.java).apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                        }
                        startActivity(openIntent)
                    } catch (e: Exception) {
                        Log.w(TAG, "Failed to launch MainActivity for biometric authentication: ${e.message}")
                    }

                    transitionToSpeaking(biometricText)
                    return@launch
                }

                if (reply?.requiresConfirmation == true) {
                    val hasMicPermission = checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
                        android.content.pm.PackageManager.PERMISSION_GRANTED
                    pendingVoiceToolName = reply.pendingActionName
                    pendingVoiceAction = reply.pendingArgs
                    Log.i(TAG, "Pending voice action saved: tool=${pendingVoiceToolName}, hasArgs=${pendingVoiceAction != null}")
                    _isInteractingViaVoice.value = true
                    _isVoiceMode.value = true
                    _isWaitingForVoiceConfirm.value = true
                    awaitingConfirmation = true
                    _conversationVersion.value += 1
                    if (hasMicPermission) {
                        val confirmQuestion = if (reply.text.isNotBlank()) reply.text else "JARVIS xin phép: ${reply.pendingActionName ?: "thực hiện thao tác"}. Xác nhận chứ?"
                        transitionToSpeaking(confirmQuestion)
                    } else {
                        _isInteractingViaVoice.value = false
                        _isVoiceMode.value = false
                        transitionToSpeaking(replyText ?: "Thao tác yêu cầu xác nhận trước khi thực hiện.")
                    }
                    return@launch
                }

                if (!replyText.isNullOrBlank()) {
                    recordSessionTurn(prompt, replyText)
                    scope.launch(Dispatchers.IO) {
                        try {
                            // Cách 2: Persist all voice turns in the same active multi-turn Session
                            // (isForeground = true) instead of splitting every Q&A into 1-turn QuickCalls.
                            chatRepo?.addMessageOrQuickCall(
                                question = prompt,
                                answer = replyText,
                                isForeground = true
                            )
                            _conversationVersion.value += 1
                        } catch (e: Exception) {
                            Log.w(TAG, "Failed to persist service conversation: ${e.message}")
                        }
                    }
                    lastSpeechWasProactive = false
                    lastSpeechWasError = false
                    endSessionAfterSpeech = reply.endSession
                    val textToSpeak = reply.spokenText.takeIf { it.isNotBlank() } ?: PersonaPrompts.cleanForSpeech(replyText)
                    transitionToSpeaking(textToSpeak)
                } else {
                    handleVoiceError(
                        hudMessage = "Không nhận được phản hồi từ hệ thống",
                        speakText = "Đã xảy ra lỗi khi xử lý câu hỏi."
                    )
                }
            } catch (e: TimeoutCancellationException) {
                if (currentThinkingRequestId == requestId) {
                    Log.w(TAG, "Brain.ask timeout after 90000ms")
                    cancelThinkingTimeout()
                    handleVoiceError(
                        hudMessage = "Quá trình nghiên cứu mất quá nhiều thời gian, vui lòng thử lại sau.",
                        speakText = "Quá trình nghiên cứu mất quá nhiều thời gian, vui lòng thử lại sau."
                    )
                }
            } catch (e: Exception) {
                if (currentThinkingRequestId == requestId && isActive) {
                    Log.e(TAG, "Brain.ask error: ${e.message}", e)
                    cancelThinkingTimeout()
                    handleVoiceError(
                        hudMessage = "Lỗi xử lý: ${e.message}",
                        speakText = "Đã xảy ra lỗi khi kết nối bộ não."
                    )
                }
            } finally {
                if (currentThinkingRequestId == requestId) {
                    cancelThinkingTimeout()
                    if (_state.value is JarvisState.Thinking) {
                        transitionToStandby()
                    }
                }
            }
        }
    }

    private fun onConfirmationResult(text: String) {
        isListeningForConfirmation = false
        awaitingConfirmation = false
        _isWaitingForVoiceConfirm.value = false
        if (text.isBlank()) {
            onConfirmationTimeout()
            return
        }

        when {
            isUserConfirming(text) -> {
                scope.launch {
                    val toolName = pendingVoiceToolName
                    val toolArgs = pendingVoiceAction
                    pendingVoiceToolName = null
                    pendingVoiceAction = null
                    awaitingConfirmation = false
                    isListeningForConfirmation = false
                    _isWaitingForVoiceConfirm.value = false

                    if (toolName != null && toolArgs != null) {
                        val res = withContext(Dispatchers.IO) {
                            toolExecutor?.execute(
                                name = toolName,
                                args = toolArgs,
                                speakerScore = lastSpeakerVerifyScore,
                                isOwner = isOwnerSessionAuthenticated(),
                                isSessionApproved = true,
                                isVoiceInput = true,
                                ownerVerifiedAtElapsedMs = ownerVerifiedAtElapsedMs,
                                ownerId = getVerifiedOwnerId()
                            )
                        }
                        _conversationVersion.value += 1

                        val isSuccess = res?.data?.optBoolean("success", false) == true

                        if (isSuccess && (toolName == "place_call" || toolName == "open_settings")) {
                            Log.i(TAG, "$toolName succeeded, skipping rephrase + TTS")
                            transitionToStandby()
                            return@launch
                        }

                        val externalUiTools = setOf("set_alarm", "create_event")
                        if (isSuccess && toolName in externalUiTools) {
                            Log.i(TAG, "$toolName succeeded. Skipping TTS (external app takes over audio/UI)")
                            transitionToStandby()
                            return@launch
                        }

                        val rawMsg = res?.data?.optString("message").orEmpty().ifBlank { "Đã thực hiện." }
                        val msg = if (isSuccess) {
                            val localBrain = brain as? LocalBrain
                            if (localBrain != null) {
                                withContext(Dispatchers.IO) {
                                    localBrain.rephraseToolResult("xác nhận thao tác", rawMsg)
                                }
                            } else {
                                rawMsg
                            }
                        } else {
                            rawMsg
                        }
                        transitionToSpeaking(msg)
                    } else {
                        Log.w(TAG, "Pending voice action lost, cannot execute")
                        transitionToSpeaking("Không tìm thấy thao tác đang chờ, vui lòng thử lại.")
                    }
                }
            }

            isUserRejecting(text) -> {
                pendingVoiceToolName = null
                pendingVoiceAction = null
                awaitingConfirmation = false
                isListeningForConfirmation = false
                _isWaitingForVoiceConfirm.value = false
                scope.launch {
                    withContext(Dispatchers.IO) {
                        toolExecutor?.rejectLatestPendingApproval()
                    }
                    _conversationVersion.value += 1
                    transitionToSpeaking("Đã hủy")
                }
            }

            else -> {
                onConfirmationTimeout()
            }
        }
    }

    private fun onConfirmationTimeout() {
        pendingVoiceToolName = null
        pendingVoiceAction = null
        awaitingConfirmation = false
        isListeningForConfirmation = false
        _isWaitingForVoiceConfirm.value = false
        sttEngine?.stopListening()
        scope.launch {
            withContext(Dispatchers.IO) {
                toolExecutor?.rejectLatestPendingApproval()
            }
            _conversationVersion.value += 1
            transitionToSpeaking("Tôi không nghe rõ, đã hủy hành động")
        }
    }

    suspend fun requestAutomationVoiceConfirmation(actionDescription: String): Boolean {
        val prompt = "Ngài có chắc muốn $actionDescription không? Nói 'xác nhận' để tiếp tục."
        transitionToSpeaking(prompt)
        delay(2500L)

        val deferred = CompletableDeferred<Boolean>()
        val listener = object : SttEngine.Listener {
            override fun onReady() {}
            override fun onPartialResult(text: String) {
                if (isUserConfirming(text)) {
                    if (!deferred.isCompleted) deferred.complete(true)
                } else if (isUserRejecting(text)) {
                    if (!deferred.isCompleted) deferred.complete(false)
                }
            }
            override fun onFinalResult(text: String) {
                if (isUserConfirming(text)) {
                    if (!deferred.isCompleted) deferred.complete(true)
                } else {
                    if (!deferred.isCompleted) deferred.complete(false)
                }
            }
            override fun onError(message: String) {
                if (!deferred.isCompleted) deferred.complete(false)
            }
        }

        val engine = sttEngine
        val hasMic = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (engine == null || !hasMic) {
            Log.w(TAG, "Automation confirmation denied: engine=${engine != null} hasMic=$hasMic")
            return false
        }
        val started = runCatching { engine.startListening(listener) }.isSuccess && engine.isListening()
        if (!started) {
            Log.w(TAG, "Automation confirmation denied: STT could not start")
            return false
        }
        val confirmed = withTimeoutOrNull(5000L) {
            deferred.await()
        } ?: false
        runCatching { engine.stopListening() }
        if (!confirmed) {
            transitionToSpeaking("Đã hủy thao tác.")
        }
        return confirmed
    }

    private fun enqueueTtsSentence(sentence: String) {
        if (sentence.isBlank()) return
        val clean = AndroidTextToSpeech.stripMarkdown(sentence)
        if (clean.isBlank()) return

        if (!isSentenceStreamingActive || _state.value !is JarvisState.Speaking) {
            pendingSentenceQueue.add(clean)
            startSentenceStreaming()
        } else {
            Log.i(TAG, "TTS streaming active, appending chunk: '$clean'")
            tts?.speakStreaming(listOf(clean), flush = false)
        }
    }

    private fun startSentenceStreaming() {
        if (pendingSentenceQueue.isEmpty()) return
        isSentenceStreamingActive = true
        val sentencesToSpeak = pendingSentenceQueue.toList()
        pendingSentenceQueue.clear()

        _isInteractingViaVoice.value = true
        cancelTimeouts()
        listeningSetupJob?.cancel()
        bargeInJob?.cancel()
        bargeInJob = null
        _audioLevel.value = 0f
        speakingStartedAt = System.currentTimeMillis()

        audioFocusManager?.requestFocus()
        audioRouteManager?.applyForState(AudioRouteState.SPEAKING)

        val firstSentence = sentencesToSpeak.firstOrNull().orEmpty()
        LatencyTracer.mark(LatencyTracer.Milestone.TTS_START)
        updateState(JarvisState.Speaking(text = firstSentence))

        tts?.speakStreaming(sentencesToSpeak, flush = true)
    }

    private var speakingStartedAt = 0L
    private var isSpeakingProactive = false
    @Volatile
    private var restoreMutedAfterSpeech = false

    /**
     * SPEAKING: Trạng thái phát âm phản hồi (Speaking)
     * Đọc câu trả lời hoặc câu hỏi xin phép phê duyệt bằng tổng hợp giọng nói TTS.
     */
    private fun transitionToSpeaking(text: String, isProactive: Boolean = false) {
        if (isSentenceStreamingActive) {
            Log.i(TAG, "Sentence streaming TTS active, skipping duplicate full speak")
            return
        }
        _isInteractingViaVoice.value = true
        cancelTimeouts()
        listeningSetupJob?.cancel()
        bargeInJob?.cancel()
        bargeInJob = null
        _audioLevel.value = 0f
        speakingStartedAt = System.currentTimeMillis()
        isSpeakingProactive = isProactive
        isSpeakingProactive = isProactive

        audioFocusManager?.requestFocus()
        audioRouteManager?.applyForState(AudioRouteState.SPEAKING)
        Log.i(TAG, "TTS start: scoActive=${audioRouteManager?.isScoActive()}, route=${audioRouteManager?.currentState()}")

        val cleanText = AndroidTextToSpeech.stripMarkdown(text)
        LatencyTracer.mark(LatencyTracer.Milestone.TTS_START)
        updateState(JarvisState.Speaking(text = cleanText))
        Log.i(TAG, "TTS started (chars=${cleanText.length}, isProactive=$isProactive)")

        // MỤC 3.5: Kích hoạt Barge-in (Ngắt lời khi người dùng nói to)
        val pipeline = audioPipeline
        if (pipeline != null && !awaitingConfirmation && !isSpeakingProactive) {
            if (!pipeline.isRunning()) {
                pipeline.start()
            }
            bargeInJob = scope.launch {
                pipeline.pcmFlow.collect {
                    if (_state.value is JarvisState.Speaking) {
                        val currentRms = pipeline.currentRms
                        if (currentRms > 2500.0 && System.currentTimeMillis() - speakingStartedAt > 1500L) {
                            Log.i(TAG, "Barge-in detected! Stopping TTS. (rms=$currentRms)")
                            tts?.stop()
                            transitionToStandby()
                        }
                    }
                }
            }
        }

        tts?.speak(text)
    }

    /**
     * Speaks a short error sentence via TTS and displays error on HUD
     */
    private fun handleVoiceError(hudMessage: String, speakText: String) {
        cancelTimeouts()
        _audioLevel.value = 0f
        sttEngine?.stopListening()
        audioRouteManager?.applyForState(AudioRouteState.SPEAKING)
        audioFocusManager?.requestFocus()
        activeErrorSpeech = true
        updateState(JarvisState.Error(message = hudMessage))
        Log.i(TAG, "TTS error feedback started (chars=${speakText.length}, route=${audioRouteManager?.currentState()})")
        tts?.speak(speakText)
    }

    enum class HapticPattern {
        TICK,
        DOUBLE_PULSE
    }

    private var lastHapticTimeMs = 0L

    @SuppressLint("MissingPermission")
    private fun triggerHapticFeedback(pattern: HapticPattern = HapticPattern.TICK) {
        if (!hapticFeedbackEnabled) {
            Log.d(TAG, "HAPTIC pattern=$pattern suppressed=disabled")
            return
        }
        val now = SystemClock.elapsedRealtime()
        if (now - lastHapticTimeMs < 2000L) {
            Log.d(TAG, "HAPTIC pattern=$pattern suppressed=throttle elapsedMs=${now - lastHapticTimeMs}")
            return
        }
        lastHapticTimeMs = now
        Log.i(TAG, "HAPTIC pattern=$pattern dispatch=1 elapsedMs=$now")
        try {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (getSystemService(VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(VIBRATOR_SERVICE) as? Vibrator
            } ?: return

            when (pattern) {
                HapticPattern.TICK -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        vibrator.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK))
                    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        vibrator.vibrate(VibrationEffect.createOneShot(50L, VibrationEffect.DEFAULT_AMPLITUDE))
                    } else {
                        @Suppress("DEPRECATION")
                        vibrator.vibrate(50L)
                    }
                }
                HapticPattern.DOUBLE_PULSE -> {
                    val timings = longArrayOf(0L, 60L, 80L, 60L)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        vibrator.vibrate(VibrationEffect.createWaveform(timings, -1))
                    } else {
                        @Suppress("DEPRECATION")
                        vibrator.vibrate(timings, -1)
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to trigger haptic feedback: ${e.message}")
        }
    }

    private fun playVerifyTone(passed: Boolean) {
        if (!soundFeedbackEnabled) return
        try {
            val toneType = if (passed) ToneGenerator.TONE_PROP_ACK else ToneGenerator.TONE_PROP_NACK
            val toneGenerator = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 60)
            toneGenerator.startTone(toneType, 100)
            mainHandler.postDelayed({
                try {
                    toneGenerator.release()
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to release ToneGenerator: ${e.message}")
                }
            }, 180L)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to play verify tone: ${e.message}")
        }
    }

    private fun scheduleOwnerNotificationRefresh() {
        cancelOwnerNotificationRefresh()
        if (_ownerSessionState.value.isHeadsetPersistent) {
            return
        }
        val runnable = object : Runnable {
            override fun run() {
                updateNotificationContent(_state.value)
                if (isOwnerSessionAuthenticated() && !_ownerSessionState.value.isHeadsetPersistent) {
                    mainHandler.postDelayed(this, NOTIFICATION_REFRESH_INTERVAL_MS)
                } else {
                    ownerNotificationRefreshRunnable = null
                }
            }
        }
        ownerNotificationRefreshRunnable = runnable
        mainHandler.postDelayed(runnable, NOTIFICATION_REFRESH_INTERVAL_MS)
    }

    private fun cancelOwnerNotificationRefresh() {
        ownerNotificationRefreshRunnable?.let { mainHandler.removeCallbacks(it) }
        ownerNotificationRefreshRunnable = null
    }

    private fun playThinkingCue() {
        triggerHapticFeedback()
        try {
            val toneGenerator = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 50)
            toneGenerator.startTone(ToneGenerator.TONE_PROP_ACK, 80)
            mainHandler.postDelayed({
                try {
                    toneGenerator.release()
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to release ToneGenerator: ${e.message}")
                }
            }, 150L)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to play thinking cue: ${e.message}")
        }
    }

    /**
     * Media apps such as TikTok/YouTube on this device keep rendering after both
     * GAIN_TRANSIENT_MAY_DUCK and GAIN_TRANSIENT_EXCLUSIVE focus requests, so SpeechRecognizer
     * hears the video instead of the owner and never produces a partial/final command.
     * Pause only the other playing media session controllers directly. Do NOT dispatch a
     * MEDIA_PAUSE/MEDIA_PLAY key event: JARVIS's own active MediaSession claimed it and
     * turn it into a MEDIA_BUTTON wake, causing an endless wake/STT loop.
     */
    private fun pauseExternalMediaForListening() {
        if (pausedExternalMediaForListening) return
        val manager = getSystemService(MEDIA_SESSION_SERVICE) as? MediaSessionManager ?: return
        val sessions = runCatching {
            manager.getActiveSessions(ComponentName(this, JarvisNotificationListener::class.java))
        }.getOrElse {
            Log.w(TAG, "Cannot query active media sessions (notification listener access?): ${it.message}")
            return
        }
        var pausedAny = false
        for (controller in sessions) {
            if (controller.packageName == packageName) continue
            val state = controller.playbackState?.state
            if (state != PlaybackState.STATE_PLAYING && state != PlaybackState.STATE_BUFFERING) continue
            runCatching { controller.transportControls.pause() }
                .onSuccess {
                    pausedExternalMediaPackages.add(controller.packageName)
                    pausedAny = true
                    Log.i(TAG, "MEDIA_SESSION paused external playback package=${controller.packageName} state=$state")
                }
                .onFailure { Log.w(TAG, "MEDIA_SESSION pause failed package=${controller.packageName}: ${it.message}") }
        }
        pausedExternalMediaForListening = pausedAny
    }

    private fun resumeExternalMediaIfPaused() {
        if (!pausedExternalMediaForListening) return
        pausedExternalMediaForListening = false
        val packages = pausedExternalMediaPackages.toSet()
        pausedExternalMediaPackages.clear()
        if (packages.isEmpty()) return
        val manager = getSystemService(MEDIA_SESSION_SERVICE) as? MediaSessionManager ?: return
        val sessions = runCatching {
            manager.getActiveSessions(ComponentName(this, JarvisNotificationListener::class.java))
        }.getOrNull() ?: return
        for (controller in sessions) {
            if (controller.packageName !in packages) continue
            val state = controller.playbackState?.state
            if (state == PlaybackState.STATE_PLAYING || state == PlaybackState.STATE_BUFFERING) continue
            runCatching { controller.transportControls.play() }
                .onSuccess { Log.i(TAG, "MEDIA_SESSION resumed package=${controller.packageName} stateBefore=$state") }
                .onFailure { Log.w(TAG, "MEDIA_SESSION resume failed package=${controller.packageName}: ${it.message}") }
        }
    }

    private fun transitionToMuted(fromUserAction: Boolean = false) {
        awaitingConfirmation = false
        isListeningForConfirmation = false
        _isInteractingViaVoice.value = false
        _isVoiceMode.value = false
        if (fromUserAction) {
            userMutedSetting = true
            scope.launch(Dispatchers.IO) {
                settingsRepository?.saveUserMuted(true)
            }
        }
        bargeInJob?.cancel()
        bargeInJob = null
        thinkingJob?.cancel()
        thinkingJob = null
        listeningSetupJob?.cancel()
        cancelTimeouts()
        audioRouteManager?.applyForState(AudioRouteState.MUTED)
        audioFocusManager?.abandonFocus()
        resumeExternalMediaIfPaused()
        _audioLevel.value = 0f
        silentKeeper?.stop()
        detector?.stopListening()
        sttEngine?.stopListening()
        tts?.stop()
        audioPipeline?.release()
        audioPipeline = null
        _wakeWordOn.value = false
        isLiveModeEnabled = false
        updateState(JarvisState.Muted)
    }

    private fun cancelListeningTimeout() {
        if (listeningTimeoutRunnable != null || listeningTimerKind != "none") {
            Log.d(TAG, "STT timer cleared kind=$listeningTimerKind sessionId=$listeningSessionId")
        }
        listeningTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        listeningTimeoutRunnable = null
        listeningTimerKind = "none"
    }

    private fun armListeningTimeout(
        kind: String,
        timeoutMs: Long,
        triggerTimestampMs: Long,
        onTimeout: () -> Unit
    ) {
        cancelListeningTimeout()
        val sessionId = listeningSessionId
        listeningTimerKind = kind
        val runnable = Runnable {
            if (sessionId != listeningSessionId || listeningTimerKind != kind) return@Runnable
            listeningTimerKind = "none"
            listeningTimeoutRunnable = null
            Log.w(TAG, "STT timer fired kind=$kind timeoutMs=$timeoutMs triggerTimestamp=$triggerTimestampMs sessionId=$sessionId")
            onTimeout()
        }
        listeningTimeoutRunnable = runnable
        mainHandler.postDelayed(runnable, timeoutMs)
        Log.d(TAG, "STT timer armed kind=$kind timeoutMs=$timeoutMs triggerTimestamp=$triggerTimestampMs sessionId=$sessionId")
    }

    private fun handleEmergencyStopCommand(text: String) {
        cancelTimeouts()
        _audioLevel.value = 0f
        sttEngine?.stopListening()

        // Emergency Stop accepts commands from ANYONE (bypasses isOwner, per Spec 6.1)
        val speakText = "Đã thực thi dừng khẩn cấp."
        Log.w(TAG, "Voice emergency stop command accepted (chars=${text.length})")

        scope.launch(Dispatchers.IO) {
            try {
                db?.logDao()?.insert(
                    LogEntity(
                        userId = if (lastSpeakerIsOwner) "owner" else "unknown",
                        action = "EMERGENCY_STOP",
                        details = "Thực thi dừng khẩn cấp qua giọng nói \"$text\"",
                        riskLevel = 0,
                        decision = "ALLOW",
                        result = "SUCCESS"
                    )
                )
                db?.approvalDao()?.expireOld()
            } catch (_: Exception) {}
        }

        activeErrorSpeech = false
        updateState(JarvisState.Speaking(text = speakText))
        tts?.speak(speakText)

        mainHandler.postDelayed({
            transitionToStandby()
        }, 1500L)
    }

    private fun cancelThinkingTimeout() {
        thinkingTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        thinkingTimeoutRunnable = null
    }

    private fun handleSleepCommand(text: String) {
        cancelTimeouts()
        _audioLevel.value = 0f
        sttEngine?.stopListening()

        // Mã 1: Đúng câu lệnh mute (isSleepCommand)
        // Mã 2: Đúng giọng chủ nhân (lastSpeakerIsOwner)
        if (lastSpeakerIsOwner) {
            val title = VoicePersona.resolveOwnerTitle(getVerifiedOwnerId(), lastSpeakerName)
            val speakText = "Tôi tạm nghỉ đây, thưa ${title}."
            Log.i(TAG, "Voice sleep command accepted. Muting microphone.")

            scope.launch(Dispatchers.IO) {
                try {
                    db?.logDao()?.insert(
                        LogEntity(
                            userId = "owner",
                            action = "VOICE_SLEEP_COMMAND",
                            details = "Chấp nhận lệnh ngủ qua giọng nói \"$text\"",
                            riskLevel = 1,
                            decision = "ALLOW",
                            result = "SUCCESS"
                        )
                    )
                } catch (_: Exception) {}
            }

            activeErrorSpeech = false
            updateState(JarvisState.Speaking(text = speakText))
            tts?.speak(speakText)

            mainHandler.postDelayed({
                transitionToMuted()
            }, 2000L)
        } else {
            val title = VoicePersona.resolveOwnerTitle(getVerifiedOwnerId(), lastSpeakerName)
            val speakText = "Tôi chưa xác nhận được giọng ${title}, ngài vui lòng dùng nút bấm hoặc điện thoại nhé."
            Log.w(TAG, "Voice sleep command rejected: speaker verification failed.")
            handleVoiceError(
                hudMessage = "Từ chối lệnh ngắt mic (Chưa xác minh giọng)",
                speakText = speakText
            )
        }
    }

    private fun cancelTimeouts() {
        listeningSetupJob?.cancel()
        cancelListeningTimeout()
        cancelThinkingTimeout()
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "J.A.R.V.I.S Background Listening",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Notification for JARVIS Wake Word Background Service"
        }
        val manager = getSystemService(NotificationManager::class.java)
        manager?.createNotificationChannel(channel)
    }

    @SuppressLint("InlinedApi")
    private fun startForegroundNotification(): Boolean {
        val hasMicPermission = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (!hasMicPermission) {
            Log.w(TAG, "RECORD_AUDIO not granted. Cannot start FGS microphone. Stopping service.")
            stopSelf()
            return false
        }
        val notification = buildNotification(JarvisState.Standby)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            return true
        } catch (e: Exception) {
            Log.e(TAG, "startForeground MICROPHONE failed (Android 14/15 FGS restriction): ${e.message}", e)
            postProactiveNotification(this, "J.A.R.V.I.S đang chạy ngầm ở chế độ chờ.")
            stopSelf()
            return false
        }
    }

    private fun updateNotificationContent(state: JarvisState) {
        val notificationManager =
            getSystemService(NOTIFICATION_SERVICE) as? NotificationManager
        notificationManager?.notify(NOTIFICATION_ID, buildNotification(state))
    }

    private fun buildNotification(state: JarvisState): Notification {
        val intent = LauncherIntentFactory.createOpenAppIntent(this)
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val muteIntent = Intent(this, JarvisService::class.java).apply {
            action = ACTION_TOGGLE_MUTE
        }
        val mutePendingIntent = PendingIntent.getService(
            this,
            1,
            muteIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val stopIntent = Intent(this, JarvisService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            2,
            stopIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val isOwnerActive = isOwnerSessionAuthenticated()
        val isHeadsetPersistent = isOwnerActive && _ownerSessionState.value.isHeadsetPersistent
        val remainingMinutes = if (isOwnerActive && !isHeadsetPersistent) {
            _ownerSessionState.value.remainingMinutesAt(SystemClock.elapsedRealtime())
        } else {
            0
        }
        val statusText = formatNotificationStatus(
            state = state,
            isVerifying = isVerifyingSpeaker,
            isOwnerActive = isOwnerActive,
            remainingMinutes = remainingMinutes,
            isHeadsetPersistent = isHeadsetPersistent
        )
        val roleSubText = when {
            isVerifyingSpeaker -> "XÁC THỰC"
            isOwnerActive && isHeadsetPersistent -> "ĐÃ MỞ · TAI NGHE"
            isOwnerActive -> "ĐÃ MỞ · ${remainingMinutes}p"
            else -> "CÔNG KHAI"
        }
        val accentColor = notificationAccentColor(state)
        val titleText = formatNotificationTitle(state)

        val isMuted = state is JarvisState.Muted
        val muteActionTitle = if (isMuted) "Bật mic" else "Tắt mic"
        val muteActionIcon = if (isMuted) {
            com.jarvis.mobile.R.drawable.ic_action_mic
        } else {
            com.jarvis.mobile.R.drawable.ic_action_mic_off
        }

        val publicVersion = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("J.A.R.V.I.S")
            .setContentText("Đang hoạt động ở chế độ nền")
            .setSmallIcon(com.jarvis.mobile.R.drawable.ic_stat_jarvis)
            .setColor(accentColor)
            .build()

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(titleText)
            .setContentText(statusText)
            .setSubText(roleSubText)
            .setSmallIcon(com.jarvis.mobile.R.drawable.ic_stat_jarvis)
            .setColor(accentColor)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(
                muteActionIcon,
                muteActionTitle,
                mutePendingIntent
            )
            .addAction(
                com.jarvis.mobile.R.drawable.ic_action_stop,
                "Dừng",
                stopPendingIntent
            )
            .build()
    }

    private fun setupMediaSession() {
        try {
            val mediaButtonIntent = Intent(Intent.ACTION_MEDIA_BUTTON).apply {
                setClass(this@JarvisService, MediaButtonReceiver::class.java)
            }
            val pendingIntent = PendingIntent.getBroadcast(
                this,
                0,
                mediaButtonIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )

            val playbackState = PlaybackStateCompat.Builder()
                .setActions(
                    PlaybackStateCompat.ACTION_PLAY or
                            PlaybackStateCompat.ACTION_PAUSE or
                            PlaybackStateCompat.ACTION_PLAY_PAUSE or
                            PlaybackStateCompat.ACTION_STOP or
                            PlaybackStateCompat.ACTION_SKIP_TO_NEXT
                )
                .setState(PlaybackStateCompat.STATE_PLAYING, PlaybackStateCompat.PLAYBACK_POSITION_UNKNOWN, 1.0f)
                .build()

            mediaSession = MediaSessionCompat(this, "JarvisMediaSession").apply {
                setMediaButtonReceiver(pendingIntent)
                setFlags(
                    @Suppress("DEPRECATION")
                    MediaSessionCompat.FLAG_HANDLES_MEDIA_BUTTONS or
                            @Suppress("DEPRECATION")
                            MediaSessionCompat.FLAG_HANDLES_TRANSPORT_CONTROLS
                )
                setPlaybackState(playbackState)
                setCallback(object : MediaSessionCompat.Callback() {
                    override fun onMediaButtonEvent(mediaButtonEvent: Intent?): Boolean {
                        Log.d(TAG, "onMediaButtonEvent: $mediaButtonEvent")
                        val keyEvent = if (Build.VERSION.SDK_INT >= 33) {
                            mediaButtonEvent?.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
                        } else {
                            @Suppress("DEPRECATION")
                            mediaButtonEvent?.getParcelableExtra(Intent.EXTRA_KEY_EVENT)
                        }
                        if (keyEvent?.action == KeyEvent.ACTION_DOWN) {
                            if (!headsetButtonEnabled) {
                                Log.d(TAG, "HEADSET media button ignored: headsetButton setting is disabled")
                                return false
                            }
                            Log.i(TAG, "HEADSET media button pressed -> Triggering J.A.R.V.I.S")
                            transitionToHandoff(
                                detectedMs = System.currentTimeMillis(),
                                keywordStartMs = System.currentTimeMillis() - 1000L,
                                wakeSource = WakeSource.MEDIA_BUTTON,
                                score = 1.0f
                            )
                            return true
                        }
                        return super.onMediaButtonEvent(mediaButtonEvent)
                    }
                })
                isActive = true
            }
            Log.i(TAG, "MediaSession initialized successfully for headset media button triggers")
        } catch (e: Exception) {
            Log.w(TAG, "Failed to initialize MediaSession: ${e.message}")
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        if (!alwaysOnBackground) {
            Log.i(TAG, "onTaskRemoved with alwaysOnBackground=false -> muting and stopping service")
            transitionToMuted(fromUserAction = false)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        } else {
            Log.i(TAG, "onTaskRemoved with alwaysOnBackground=true -> keeping service alive")
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        mainHandler.removeCallbacks(btDisconnectRunnable)
        if (activeInstance == this) {
            activeInstance = null
        }
        screenStateReceiver?.let { receiver ->
            try {
                unregisterReceiver(receiver)
                Log.i(TAG, "Unregistered screenStateReceiver")
            } catch (e: Exception) {
                Log.w(TAG, "Failed to unregister screenStateReceiver: ${e.message}")
            }
        }
        screenStateReceiver = null
        networkCallback?.let { cb ->
            try {
                connectivityManager?.unregisterNetworkCallback(cb)
                Log.i(TAG, "Unregistered network callback")
            } catch (e: Exception) {
                Log.w(TAG, "Failed to unregister network callback: ${e.message}")
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            (thermalListener as? PowerManager.OnThermalStatusChangedListener)?.let { listener ->
                val powerManager = getSystemService(POWER_SERVICE) as? PowerManager
                try {
                    powerManager?.removeThermalStatusListener(listener)
                    Log.i(TAG, "Removed thermal status listener")
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to remove thermal status listener: ${e.message}")
                }
            }
        }
        audioDeviceCallback?.let { cb ->
            try {
                (getSystemService(Context.AUDIO_SERVICE) as? AudioManager)?.unregisterAudioDeviceCallback(cb)
            } catch (e: Exception) {
                Log.w(TAG, "Failed to unregister AudioDeviceCallback: ${e.message}")
            }
        }
        audioDeviceCallback = null
        bluetoothReceiver?.let { receiver ->
            try {
                unregisterReceiver(receiver)
                Log.i(TAG, "Unregistered BluetoothReceiver")
            } catch (e: Exception) {
                Log.w(TAG, "Failed to unregister BluetoothReceiver: ${e.message}")
            }
        }
        dynamicBatteryReceiver?.let { receiver ->
            try {
                unregisterReceiver(receiver)
                Log.i(TAG, "Unregistered dynamic BatteryReceiver")
            } catch (e: Exception) {
                Log.w(TAG, "Failed to unregister dynamic BatteryReceiver: ${e.message}")
            }
        }
        try {
            unregisterReceiver(powerConnectionReceiver)
            Log.i(TAG, "Unregistered powerConnectionReceiver")
        } catch (e: Exception) {
            Log.w(TAG, "Failed to unregister powerConnectionReceiver: ${e.message}")
        }
        Log.d(TAG, "JarvisService onDestroy")
        wakeOverlayManager?.destroy()
        wakeOverlayManager = null
        wakeKeywordVerifier?.close()
        wakeKeywordVerifier = null
        cancelOwnerNotificationRefresh()
        listeningSetupJob?.cancel()
        audioRouteManager?.applyForState(AudioRouteState.MUTED)
        silentKeeper?.stop()
        mediaSession?.release()
        transitionToMuted()
        try {
            if (backgroundWakeLock?.isHeld == true) backgroundWakeLock?.release()
        } catch (_: Exception) {}
        backgroundWakeLock = null
        tts?.shutdown()
        scope.cancel()
    }
}
