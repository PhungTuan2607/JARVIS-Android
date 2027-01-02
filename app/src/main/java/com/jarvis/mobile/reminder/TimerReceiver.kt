package com.jarvis.mobile.reminder

import android.R
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.RingtoneManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import androidx.core.app.NotificationCompat
import com.jarvis.mobile.voice.audio.AudioFocusManager
import com.jarvis.mobile.voice.audio.AudioRouteManager
import com.jarvis.mobile.voice.audio.AudioRouteState
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

class TimerReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "TimerReceiver"
        const val CHANNEL_ID = "jarvis_timer_channel_v1"
        const val CHANNEL_NAME = "Hẹn giờ JARVIS"
        const val EXTRA_LABEL = "extra_timer_label"
        const val EXTRA_DURATION_SECONDS = "extra_timer_duration_seconds"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val label = intent.getStringExtra(EXTRA_LABEL).orEmpty().trim()
        val durationSec = intent.getIntExtra(EXTRA_DURATION_SECONDS, 0)
        val contentText = if (label.isNotBlank()) "Hết giờ: $label" else "Hết giờ!"
        val ttsText = if (label.isNotBlank()) "Hết giờ. $label." else "Hết giờ."

        Log.i(TAG, "Timer fired: label='$label' durationSec=$durationSec")

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val audioAttributes = AudioAttributes.Builder()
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
                description = "Thông báo hẹn giờ đếm ngược từ JARVIS"
                enableVibration(true)
                setSound(alarmSound, audioAttributes)
            }
            nm.createNotificationChannel(channel)
        }

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(com.jarvis.mobile.R.drawable.ic_stat_jarvis)
            .setColor(0xFFFF8A3D.toInt())
            .setContentTitle("J.A.R.V.I.S · Hẹn giờ")
            .setContentText(contentText)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setSound(alarmSound, AudioManager.STREAM_ALARM)
            .setDefaults(NotificationCompat.DEFAULT_VIBRATE)
            .setAutoCancel(true)
            .build()

        try {
            nm.notify((System.currentTimeMillis() % 100000).toInt(), notification)
        } catch (_: SecurityException) {
        }

        speakTimerFinished(context, ttsText)
    }

    private fun speakTimerFinished(context: Context, utterance: String) {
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
                        Log.i(TAG, "Route-Restore: Restoring route to $restoreTarget")
                        audioRouteManager.applyForState(restoreTarget)
                    }
                }
                audioFocusManager.abandonFocus()
                tts?.stop()
                tts?.shutdown()
                pendingResult.finish()
            }
        }

        handler.postDelayed(finishSpeech, 20_000L)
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
                    @Deprecated("Deprecated in Java")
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
                val params = Bundle().apply {
                    putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f)
                }
                val result = engine.speak(utterance, TextToSpeech.QUEUE_FLUSH, params, UUID.randomUUID().toString())
                if (result == TextToSpeech.ERROR) finishSpeech()
            }
        } catch (_: Exception) {
            finishSpeech()
        }
    }
}
