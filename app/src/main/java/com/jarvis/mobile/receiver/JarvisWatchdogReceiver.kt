package com.jarvis.mobile.receiver

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.util.Log
import com.jarvis.mobile.voice.service.JarvisService

/**
 * Periodic AlarmManager watchdog that keeps J.A.R.V.I.S alive overnight on
 * aggressive OEM skins (Samsung One UI Doze / deep sleep) and re-schedules itself.
 */
class JarvisWatchdogReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "JarvisWatchdog"
        const val ACTION_WATCHDOG = "com.jarvis.mobile.ACTION_WATCHDOG"
        private const val INTERVAL_MS = 30L * 60L * 1000L // 30 minutes
        private const val REQUEST_CODE = 7742

        fun schedule(context: Context) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val pi = createPendingIntent(context)
            val triggerAt = SystemClock.elapsedRealtime() + INTERVAL_MS
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pi)
                } else {
                    am.setExact(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pi)
                }
                Log.d(TAG, "Watchdog scheduled for +30 min")
            } catch (e: SecurityException) {
                am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pi)
            } catch (e: Exception) {
                Log.w(TAG, "Failed to schedule watchdog: ${e.message}")
            }
        }

        private fun createPendingIntent(context: Context): PendingIntent {
            val intent = Intent(context, JarvisWatchdogReceiver::class.java).apply {
                action = ACTION_WATCHDOG
            }
            return PendingIntent.getBroadcast(
                context,
                REQUEST_CODE,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
    }

    override fun onReceive(context: Context, intent: Intent?) {
        Log.i(TAG, "Watchdog tick received (active=${JarvisService.activeInstance != null})")
        schedule(context)
        val active = JarvisService.activeInstance
        if (active == null) {
            val startIntent = Intent(context, JarvisService::class.java).apply {
                action = JarvisService.ACTION_START
            }
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(startIntent)
                } else {
                    context.startService(startIntent)
                }
            }.onFailure { e ->
                Log.w(TAG, "Could not restart JarvisService from watchdog (expected under strict BAL): ${e.message}")
            }
        }
    }
}
