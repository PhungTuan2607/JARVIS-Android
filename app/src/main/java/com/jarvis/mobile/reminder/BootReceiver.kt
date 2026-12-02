package com.jarvis.mobile.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.jarvis.mobile.data.local.JarvisDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            val pendingResult = goAsync()
            val db = JarvisDatabase.getInstance(context)
            val scheduler = ReminderScheduler(context)

            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val pendingReminders = db.reminderDao().getPending()
                    val now = System.currentTimeMillis()

                    for (reminder in pendingReminders) {
                        if (reminder.targetEpochMillis > now) {
                            scheduler.scheduleReminder(
                                id = reminder.id,
                                title = reminder.title,
                                targetEpochMillis = reminder.targetEpochMillis,
                                isAlarm = reminder.isAlarm
                            )
                        }
                    }
                } catch (_: Exception) {
                } finally {
                    pendingResult.finish()
                }
            }
        }
    }
}
