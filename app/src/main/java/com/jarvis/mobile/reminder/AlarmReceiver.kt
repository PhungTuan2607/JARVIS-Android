package com.jarvis.mobile.reminder

import android.R
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.core.app.NotificationCompat
import com.jarvis.mobile.data.local.JarvisDatabase
import com.jarvis.mobile.voice.audio.AudioFocusManager
import com.jarvis.mobile.voice.audio.AudioRouteManager
import com.jarvis.mobile.voice.audio.AudioRouteState
import com.jarvis.mobile.voice.persona.VoicePersona
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

class AlarmReceiver : BroadcastReceiver() {

    companion object {
        const val CHANNEL_ID = "jarvis_reminders_channel_v2"
        const val CHANNEL_NAME = "Nhắc nhở & Báo thức JARVIS"
        const val EXTRA_ID = "extra_reminder_id"
        const val EXTRA_TITLE = "extra_reminder_title"
        const val EXTRA_MESSAGE = "extra_reminder_message"
        private const val DEFAULT_REMINDER_NAME = "nhắc nhở của chủ nhân"

        internal fun extractReminderName(rawMessage: String?): String {
            var cleaned = rawMessage?.trim().orEmpty()
            if (cleaned.isBlank()) return DEFAULT_REMINDER_NAME

            val creationPrefixRegex = Regex(
                """^(?:thưa\s+(?:ngài|cô\s+chủ|quý\s+khách)[,:]?\s*)?(?:đã\s+đặt\s+(?:nhắc\s+nhở|nhắc\s+việc|báo\s+thức)\s+)""",
                RegexOption.IGNORE_CASE
            )
            cleaned = creationPrefixRegex.replace(cleaned, "").trim()
            if (cleaned.contains("vào lúc", ignoreCase = true)) {
                cleaned = cleaned.substringBefore("vào lúc").trim()
            }
            cleaned = cleaned.trim('\'', '"', '.', ' ')
            return cleaned.ifBlank { DEFAULT_REMINDER_NAME }
        }

        internal fun buildReminderNotificationText(rawMessage: String?): String {
            return "Đến giờ: ${extractReminderName(rawMessage)}"
        }

        internal fun buildReminderTtsText(rawMessage: String?): String {
            val addr = VoicePersona.resolveCapitalizedAddress(null, null)
            return "$addr, đã đến giờ: ${extractReminderName(rawMessage)}"
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        val reminderId = intent.getLongExtra(EXTRA_ID, -1L)
        val title = intent.getStringExtra(EXTRA_TITLE) ?: "J.A.R.V.I.S Nhắc nhở"
        val rawMessage = intent.getStringExtra(EXTRA_MESSAGE)
        val notificationText = buildReminderNotificationText(rawMessage)
        val ttsText = buildReminderTtsText(rawMessage)

        if (reminderId > 0L) {
            val pendingResult = goAsync()
            val db = JarvisDatabase.getInstance(context)
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    db.reminderDao().markCompleted(reminderId)
                } catch (_: Exception) {
                } finally {
                    pendingResult.finish()
                }
            }
        }

        val notificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val alarmAudioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val alarmSound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                CHANNEL_NAME,
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Kênh thông báo nhắc nhở và báo thức từ JARVIS"
                enableVibration(true)
                setSound(alarmSound, alarmAudioAttributes)
            }
            notificationManager.createNotificationChannel(channel)
        }

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(com.jarvis.mobile.R.drawable.ic_stat_jarvis)
            .setColor(0xFFFF8A3D.toInt())
            .setContentTitle(title)
            .setContentText(notificationText)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setSound(alarmSound, AudioManager.STREAM_ALARM)
            .setDefaults(NotificationCompat.DEFAULT_VIBRATE)
            .setAutoCancel(true)
            .build()

        try {
            notificationManager.notify((System.currentTimeMillis() % 100000).toInt(), notification)
        } catch (_: SecurityException) {
        }

        speakReminder(context, ttsText)
    }

    private fun speakReminder(context: Context, utterance: String) {
        val pendingResult = goAsync()
        val handler = Handler(Looper.getMainLooper())
        val finished = AtomicBoolean(false)
        val audioFocusManager = AudioFocusManager.getInstance(context)
        val audioRouteManager = AudioRouteManager.getInstance(context)
        var tts: TextToSpeech? = null
        var routeChanged = false
        var prevRoute: AudioRouteState? = null

        val finishSpeech = {
            if (finished.compareAndSet(false, true)) {
                handler.removeCallbacksAndMessages(null)
                if (routeChanged) {
                    routeChanged = false
                    val restoreTarget = prevRoute
                    if (restoreTarget != null && restoreTarget != audioRouteManager.currentState()) {
                        android.util.Log.i("AlarmReceiver", "Route-Restore: Restoring route to $restoreTarget")
                        audioRouteManager.applyForState(restoreTarget)
                    }
                }
                audioFocusManager.abandonFocus()
                tts?.stop()
                tts?.shutdown()
                pendingResult.finish()
            }
        }

        handler.postDelayed(finishSpeech, 45_000L)
        try {
            tts = TextToSpeech(context.applicationContext) { status ->
                if (finished.get()) return@TextToSpeech
                if (status != TextToSpeech.SUCCESS) {
                    finishSpeech()
                    return@TextToSpeech
                }

                val engine = tts ?: run {
                    finishSpeech()
                    return@TextToSpeech
                }
                engine.setLanguage(Locale.forLanguageTag("vi-VN"))
                engine.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) = Unit
                    override fun onDone(utteranceId: String?) = finishSpeech()
                    override fun onError(utteranceId: String?) = finishSpeech()
                    override fun onError(utteranceId: String?, errorCode: Int) = finishSpeech()
                    override fun onStop(utteranceId: String?, interrupted: Boolean) = finishSpeech()
                })

                audioFocusManager.requestFocus(
                    usage = AudioAttributes.USAGE_ALARM,
                    focusGain = AudioManager.AUDIOFOCUS_GAIN_TRANSIENT
                )
                prevRoute = audioRouteManager.currentState()
                audioRouteManager.applyForState(AudioRouteState.SPEAKING)
                routeChanged = true

                val audioManager = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                val maxVolumeIndex = audioManager.getStreamMaxVolume(AudioManager.STREAM_ALARM)
                audioManager.setStreamVolume(AudioManager.STREAM_ALARM, maxVolumeIndex, 0)

                val ttsParams = Bundle().apply {
                    putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f)
                }
                val result = engine.speak(utterance, TextToSpeech.QUEUE_FLUSH, ttsParams, UUID.randomUUID().toString())
                if (result == TextToSpeech.ERROR) finishSpeech()
            }
        } catch (_: Exception) {
            finishSpeech()
        }
    }
}
