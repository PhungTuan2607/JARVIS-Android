package com.jarvis.mobile

import android.app.Application
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.jarvis.mobile.core.di.AppContainer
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
        PDFBoxResourceLoader.init(applicationContext)
        container = AppContainer(this)
        scheduleCleanupWorker()
        scheduleDatabaseBackupWorker()
        scheduleSelfImprovementWorker()
        scheduleCalendarTriggerWorker()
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
