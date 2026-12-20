package com.jarvis.mobile.work

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.jarvis.mobile.data.local.entity.WorkflowEntity
import java.util.Calendar

object WorkflowScheduler {

    private const val TAG = "WorkflowScheduler"

    fun schedule(context: Context, workflow: WorkflowEntity) {
        if (!workflow.isEnabled) {
            cancel(context, workflow.id)
            return
        }

        try {
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val intent = Intent(context, WorkflowReceiver::class.java).apply {
                action = WorkflowReceiver.ACTION_TRIGGER_WORKFLOW
                putExtra(WorkflowReceiver.EXTRA_WORKFLOW_ID, workflow.id)
            }

            val requestCode = workflow.id.hashCode()
            val pendingIntent = PendingIntent.getBroadcast(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val timeStr = if (workflow.triggerTime.isNotBlank()) workflow.triggerTime else workflow.cronExpression
            val parts = timeStr.split(":")
            val hour = parts.getOrNull(0)?.toIntOrNull() ?: 8
            val minute = parts.getOrNull(1)?.toIntOrNull() ?: 0

            val now = Calendar.getInstance()
            val target = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, hour)
                set(Calendar.MINUTE, minute)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
                if (before(now)) {
                    add(Calendar.DAY_OF_YEAR, 1)
                }
            }

            val triggerAtMs = target.timeInMillis

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerAtMs,
                    pendingIntent
                )
            } else {
                alarmManager.setExact(
                    AlarmManager.RTC_WAKEUP,
                    triggerAtMs,
                    pendingIntent
                )
            }

            Log.d(TAG, "Scheduled AlarmManager for workflow '${workflow.name}' ($hour:$minute) at epoch $triggerAtMs")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to schedule AlarmManager for ${workflow.id}: ${e.message}", e)
        }
    }

    fun cancel(context: Context, workflowId: String) {
        try {
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val intent = Intent(context, WorkflowReceiver::class.java).apply {
                action = WorkflowReceiver.ACTION_TRIGGER_WORKFLOW
                putExtra(WorkflowReceiver.EXTRA_WORKFLOW_ID, workflowId)
            }

            val requestCode = workflowId.hashCode()
            val pendingIntent = PendingIntent.getBroadcast(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            )

            if (pendingIntent != null) {
                alarmManager.cancel(pendingIntent)
                pendingIntent.cancel()
            }
            Log.d(TAG, "Cancelled AlarmManager for workflowId=$workflowId")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to cancel AlarmManager for $workflowId: ${e.message}", e)
        }
    }
}
