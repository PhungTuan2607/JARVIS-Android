package com.jarvis.mobile.work

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.jarvis.mobile.data.repository.SettingsRepositoryImpl
import com.jarvis.mobile.domain.proactive.CalendarTriggerManager
import com.jarvis.mobile.engine.ProactiveEventEngine

class CalendarTriggerWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        return try {
            val settingsRepository = SettingsRepositoryImpl(applicationContext)
            val enabled = settingsRepository.isCalendarTriggersEnabled()
            Log.i("CalendarTriggerWorker", "Calendar triggers enabled=$enabled")
            if (enabled) {
                val engine = ProactiveEventEngine.getInstance(applicationContext)
                val manager = CalendarTriggerManager(applicationContext, engine)
                manager.checkUpcomingEvents()
            } else {
                Log.d("CalendarTriggerWorker", "Calendar triggers disabled by user")
            }
            Result.success()
        } catch (e: Exception) {
            Log.e("CalendarTriggerWorker", "CalendarTriggerWorker failed: ${e.message}", e)
            Result.retry()
        }
    }
}
