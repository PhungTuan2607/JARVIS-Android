package com.jarvis.mobile.reminder

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import com.jarvis.mobile.data.local.JarvisDatabase
import com.jarvis.mobile.data.repository.SettingsRepositoryImpl
import com.jarvis.mobile.voice.service.JarvisService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            val pendingResult = goAsync()
            val db = JarvisDatabase.getInstance(context)
            val scheduler = ReminderScheduler(context)

            val hasMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            if (!hasMic) {
                Log.i("BootReceiver", "RECORD_AUDIO not granted yet. Skip starting JarvisService on BOOT_COMPLETED.")
            }

            CoroutineScope(Dispatchers.IO).launch {
                try {
                    if (hasMic) {
                        val settingsRepo = SettingsRepositoryImpl(context.applicationContext)
                        val wakeEnabled = settingsRepo.isWakeEnabled()
                        val userMuted = settingsRepo.isUserMuted()
                        if (wakeEnabled && !userMuted) {
                            if (Build.VERSION.SDK_INT >= 35) {
                                // Android 15 forbids launching a microphone FGS from BOOT_COMPLETED.
                                // Re-arm only after the user opens the app in the foreground.
                                Log.i("BootReceiver", "Skip microphone FGS from BOOT_COMPLETED on Android 15+; awaiting foreground re-arm")
                            } else {
                                try {
                                    val serviceIntent = Intent(context, JarvisService::class.java).apply {
                                        action = JarvisService.ACTION_START
                                    }
                                    context.startForegroundService(serviceIntent)
                                    Log.i("BootReceiver", "JarvisService started on BOOT_COMPLETED")
                                } catch (e: Exception) {
                                    Log.e("BootReceiver", "Failed to start JarvisService on boot: ${e.message}", e)
                                }
                            }
                        } else {
                            Log.i("BootReceiver", "Skip starting JarvisService on boot (wakeEnabled=$wakeEnabled, userMuted=$userMuted)")
                        }
                    }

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
