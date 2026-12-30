package com.jarvis.mobile

import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.jarvis.mobile.automation.ShizukuManager
import com.jarvis.mobile.core.di.AppContainer
import com.jarvis.mobile.data.local.SpeakersDatabase
import com.jarvis.mobile.receiver.BatteryReceiver
import com.jarvis.mobile.work.CalendarTriggerWorker
import com.jarvis.mobile.work.CleanupWorker
import com.jarvis.mobile.work.DatabaseBackupWorker
import com.jarvis.mobile.work.SelfImprovementWorker
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import java.util.concurrent.TimeUnit

class JarvisApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        ShizukuManager.init(this)
        PDFBoxResourceLoader.init(applicationContext)
        container = AppContainer(this)
        try {
            SpeakersDatabase.getInstance(this)
        } catch (e: Exception) {
            Log.w("JarvisApp", "Speakers DB warm-up failed (will retry lazy): ${e.message}")
        }
        createCallNotificationChannel()
        registerDynamicBatteryReceiver()
        scheduleCleanupWorker()
        scheduleDatabaseBackupWorker()
        scheduleSelfImprovementWorker()
        scheduleCalendarTriggerWorker()
    }

    private val dynamicBatteryReceiver = BatteryReceiver()

    private fun registerDynamicBatteryReceiver() {
        runCatching {
            val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
            ContextCompat.registerReceiver(
                this,
                dynamicBatteryReceiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
        }.onFailure { e ->
            Log.w("JarvisApp", "Failed to register dynamic BatteryReceiver: ${e.message}")
        }
    }

    private fun createCallNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val name = "J.A.R.V.I.S Call Triggers"
            val descriptionText = "Thông báo thực hiện cuộc gọi từ J.A.R.V.I.S"
            val importance = NotificationManager.IMPORTANCE_HIGH
            val channel = NotificationChannel("jarvis_call_channel", name, importance).apply {
                description = descriptionText
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
            val notificationManager = getSystemService(NOTIFICATION_SERVICE) as? NotificationManager
            notificationManager?.createNotificationChannel(channel)
        }
    }

    @Suppress("DEPRECATION")
    private fun scheduleCalendarTriggerWorker() {
        val request = PeriodicWorkRequestBuilder<CalendarTriggerWorker>(15, TimeUnit.MINUTES).build()
        WorkManager.getInstance(applicationContext).enqueueUniquePeriodicWork(
            "jarvis_calendar_triggers",
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }

    @Suppress("DEPRECATION")
    private fun scheduleSelfImprovementWorker() {
        val request = PeriodicWorkRequestBuilder<SelfImprovementWorker>(12, TimeUnit.HOURS).build()
        WorkManager.getInstance(applicationContext).enqueueUniquePeriodicWork(
            "jarvis_self_improvement",
            ExistingPeriodicWorkPolicy.REPLACE,
            request
        )
    }

    @Suppress("DEPRECATION")
    private fun scheduleCleanupWorker() {
        val request = PeriodicWorkRequestBuilder<CleanupWorker>(12, TimeUnit.HOURS).build()
        WorkManager.getInstance(applicationContext).enqueueUniquePeriodicWork(
            "jarvis_cleanup",
            ExistingPeriodicWorkPolicy.REPLACE,
            request
        )
    }

    @Suppress("DEPRECATION")
    private fun scheduleDatabaseBackupWorker() {
        val request = PeriodicWorkRequestBuilder<DatabaseBackupWorker>(24, TimeUnit.HOURS).build()
        WorkManager.getInstance(applicationContext).enqueueUniquePeriodicWork(
            "jarvis_database_backup",
            ExistingPeriodicWorkPolicy.REPLACE,
            request
        )
    }
}
