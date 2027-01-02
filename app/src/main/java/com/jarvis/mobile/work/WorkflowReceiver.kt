package com.jarvis.mobile.work

import android.Manifest
import android.R
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.jarvis.mobile.data.local.JarvisDatabase
import com.jarvis.mobile.domain.task.TaskManager
import com.jarvis.mobile.domain.workflow.WorkflowEngine
import com.jarvis.mobile.domain.workflow.WorkflowGraph
import com.jarvis.mobile.tools.ToolExecutor
import com.jarvis.mobile.voice.audio.AudioFocusManager
import com.jarvis.mobile.voice.audio.AudioRouteManager
import com.jarvis.mobile.voice.audio.AudioRouteState
import com.jarvis.mobile.voice.persona.VoicePersona
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

class WorkflowReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "WorkflowReceiver"
        const val ACTION_TRIGGER_WORKFLOW = "com.jarvis.mobile.TRIGGER_WORKFLOW"
        const val EXTRA_WORKFLOW_ID = "workflow_id"
    }

    override fun onReceive(context: Context?, intent: Intent?) {
        if (context == null || intent == null) return
        val workflowId = intent.getStringExtra(EXTRA_WORKFLOW_ID) ?: return

        Log.d(TAG, "WorkflowReceiver triggered for workflowId=$workflowId")

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = JarvisDatabase.getInstance(context)
                val workflow = db.workflowDao().getWorkflowById(workflowId)
                if (workflow == null || !workflow.isEnabled) {
                    Log.d(TAG, "Workflow $workflowId skipped (not found or disabled)")
                    return@launch
                }

                Log.d(TAG, "Running automated workflow '${workflow.name}' tool=${workflow.toolName} args=${workflow.toolArgs}")

                val taskManager = TaskManager(db.taskDao())
                val taskId = taskManager.createTask("Tự động hóa: ${workflow.name}")
                taskManager.updateTask(taskId, "RUNNING", 10)

                val toolExecutor = ToolExecutor(db = db, context = context, taskManager = taskManager)

                val graphJsonStr = workflow.graphJson
                if (!graphJsonStr.isNullOrBlank()) {
                    Log.d("WORKFLOW_DEBUG", "Executing WorkflowGraph for workflowId=${workflow.id} name='${workflow.name}' graphJson=$graphJsonStr")
                    val graph = WorkflowGraph.fromJson(graphJsonStr)
                    val engine = WorkflowEngine(toolExecutor)
                    val initialContext = JSONObject()
                        .put("workflowId", workflow.id)
                        .put("workflowName", workflow.name)
                        .put("triggerTime", workflow.triggerTime)
                    val resultContext = engine.executeGraph(graph, initialContext)

                    val isSuccess = resultContext.optBoolean("success", false)
                    val lastResult = resultContext.optJSONObject("lastResult")
                    val executedCount = resultContext.optJSONArray("executedSteps")?.length() ?: 0
                    if (isSuccess) {
                        val resultText = lastResult?.optString("answer")?.ifBlank { null }
                            ?: lastResult?.optString("message")?.ifBlank { null }
                            ?: "Đã hoàn thành quy trình ($executedCount bước)"
                        taskManager.updateTask(taskId, "SUCCEEDED", 100, resultText)
                        db.workflowDao().updateLastRunAt(workflow.id, System.currentTimeMillis())

                        val notifTitle = "Tự động hóa hoàn tất"
                        val notifBody = "${workflow.name}: $resultText"
                        showNotification(context, notifTitle, notifBody, isError = false)
                        val addr = VoicePersona.resolveCapitalizedAddress(null, null)
                        speakResult(context, "$addr, tự động hóa ${workflow.name} đã chạy xong. Kết quả là: $resultText")
                    } else {
                        val errorMsg = resultContext.optString("message").ifBlank {
                            lastResult?.optString("message").orEmpty().ifBlank { "Không thể hoàn tất quy trình tự động hóa" }
                        }
                        taskManager.updateTask(taskId, "FAILED", 0, errorMsg)
                        showNotification(context, "Tự động hóa thất bại", "${workflow.name}: $errorMsg", isError = true)
                        val addr = VoicePersona.resolveCapitalizedAddress(null, null)
                        speakResult(context, "$addr, tự động hóa ${workflow.name} gặp sự cố: $errorMsg")
                    }

                    WorkflowScheduler.schedule(context, workflow)
                    return@launch
                }

                Log.d(
                    TAG,
                    "Parsing toolArgs for workflowId=${workflow.id} name='${workflow.name}' toolName='${workflow.toolName}' triggerTime='${workflow.triggerTime}' rawToolArgs='${workflow.toolArgs}'"
                )
                val argsJson = try {
                    if (workflow.toolArgs.isNotBlank()) {
                        JSONObject(workflow.toolArgs)
                    } else {
                        Log.w(TAG, "workflow.toolArgs is blank for workflowId=${workflow.id}, defaulting to empty JSONObject")
                        JSONObject()
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "JSON parse error for workflowId=${workflow.id}, rawToolArgs='${workflow.toolArgs}': ${e.message}", e)
                    JSONObject()
                }
                if (workflow.toolName == "set_reminder") {
                    if (argsJson.optString("title").isBlank() && argsJson.optString("label").isBlank()) {
                        argsJson.put("title", workflow.name)
                    }
                    val hasAnyTime = listOf("timeIso", "time", "reminderTime", "triggerTime", "timeStr", "timeString")
                        .any { argsJson.optString(it).isNotBlank() }
                    if (!hasAnyTime && workflow.triggerTime.isNotBlank()) {
                        Log.w(TAG, "set_reminder missing time in toolArgs for workflowId=${workflow.id}; injecting triggerTime='${workflow.triggerTime}'")
                        argsJson.put("time", workflow.triggerTime)
                    }
                }
                if (workflow.toolName == "web_search" && (!workflow.toolArgs.contains("query") || argsJson.optString("query", "").isBlank())) {
                    val errorMsg = "Lỗi: Tự động hóa thiếu tham số query"
                    Log.e(TAG, "Validation failed for workflow ${workflow.id}: $errorMsg (toolArgs=${workflow.toolArgs})")
                    taskManager.updateTask(taskId, "FAILED", 0, errorMsg)
                    showNotification(context, "Tự động hóa thất bại", "${workflow.name}: $errorMsg", isError = true)
                    val addr = VoicePersona.resolveCapitalizedAddress(null, null)
                    speakResult(context, "$addr, tự động hóa ${workflow.name} gặp sự cố: $errorMsg")
                    WorkflowScheduler.schedule(context, workflow)
                    return@launch
                }
                Log.d("WORKFLOW_DEBUG", "Executing workflowId=${workflow.id} tool='${workflow.toolName}' toolArgs=$argsJson")
                val toolRes = toolExecutor.execute(workflow.toolName, argsJson, isOwner = true, isSessionApproved = true)

                val isSuccess = toolRes.data.optBoolean("success", false) || toolRes.data.optBoolean("ok", false)
                if (isSuccess) {
                    val resultText = toolRes.data.optString("answer").ifBlank { toolRes.data.optString("message", "Đã thực thi thành công") }
                    taskManager.updateTask(taskId, "SUCCEEDED", 100, resultText)
                    db.workflowDao().updateLastRunAt(workflow.id, System.currentTimeMillis())

                    val notifTitle = "Tự động hóa hoàn tất"
                    val notifBody = "${workflow.name}: $resultText"
                    showNotification(context, notifTitle, notifBody, isError = false)

                    val addr = VoicePersona.resolveCapitalizedAddress(null, null)
                    val speakText = if (workflow.toolName == "set_reminder" || workflow.toolName == "set_alarm") {
                        "$addr, đã đến giờ: ${workflow.name}"
                    } else {
                        "$addr, tự động hóa ${workflow.name} đã chạy xong. Kết quả là: $resultText"
                    }
                    speakResult(context, speakText)
                } else {
                    val errorMsg = toolRes.data.optString("message").ifBlank { "Không thể hoàn tất tự động hóa" }
                    taskManager.updateTask(taskId, "FAILED", 0, errorMsg)

                    val notifTitle = "Tự động hóa thất bại"
                    val notifBody = "${workflow.name}: $errorMsg"
                    showNotification(context, notifTitle, notifBody, isError = true)

                    val addr = VoicePersona.resolveCapitalizedAddress(null, null)
                    val speakText = "$addr, tự động hóa ${workflow.name} gặp sự cố: $errorMsg"
                    speakResult(context, speakText)
                }

                // Reschedule for next day
                WorkflowScheduler.schedule(context, workflow)
            } catch (e: CancellationException) {
                Log.w(TAG, "WorkflowReceiver cancelled for workflowId=$workflowId", e)
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Error executing workflow $workflowId: ${e.message}", e)
                val notifTitle = "Tự động hóa thất bại"
                val errorMsg = e.message ?: "Lỗi không xác định"
                showNotification(context, notifTitle, errorMsg, isError = true)
                val addr = VoicePersona.resolveCapitalizedAddress(null, null)
                speakResult(context, "$addr, tự động hóa gặp sự cố: $errorMsg")
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun showNotification(context: Context, title: String, content: String, isError: Boolean = false) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val hasNotifPermission = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
                if (!hasNotifPermission) {
                    Log.w(TAG, "POST_NOTIFICATIONS permission not granted")
                }
            }

            val channelId = "jarvis_workflow_channel"
            val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return

            val channel = NotificationChannel(
                channelId,
                "Tác vụ hoàn tất",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Thông báo kết quả tác vụ và tự động hóa JARVIS"
                enableVibration(true)
            }
            notificationManager.createNotificationChannel(channel)

            val builder = NotificationCompat.Builder(context, channelId)
                .setSmallIcon(com.jarvis.mobile.R.drawable.ic_stat_jarvis)
                .setColor(if (isError) 0xFFFF5A5F.toInt() else 0xFF3FA9FF.toInt())
                .setContentTitle(title)
                .setContentText(content)
                .setStyle(NotificationCompat.BigTextStyle().bigText(content))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setDefaults(NotificationCompat.DEFAULT_ALL)
                .setAutoCancel(true)

            val notifId = (System.currentTimeMillis() % 10000).toInt()
            notificationManager.notify(notifId, builder.build())
            Log.d(TAG, "Notification shown: $title - $content (isError=$isError)")
        } catch (e: Exception) {
            Log.e(TAG, "showNotification error: ${e.message}", e)
        }
    }

    private suspend fun speakResult(context: Context, text: String) {
        val audioRouteManager = AudioRouteManager.getInstance(context)
        val initialRoute = audioRouteManager.currentState()
        if (initialRoute == AudioRouteState.LISTENING_BT ||
            initialRoute == AudioRouteState.LISTENING_PHONE ||
            initialRoute == AudioRouteState.THINKING
        ) {
            Log.w(TAG, "Workflow TTS skipped — Jarvis is $initialRoute")
            showNotification(context, "Workflow hoàn tất", text, isError = false)
            return
        }

        val audioFocusManager = AudioFocusManager.getInstance(context)
        val done = CompletableDeferred<Unit>()
        val cleaned = AtomicBoolean(false)
        var routeChanged = false
        var prevRoute: AudioRouteState? = null
        var tts: TextToSpeech? = null
        val cleanupSpeech = {
            if (cleaned.compareAndSet(false, true)) {
                if (routeChanged) {
                    routeChanged = false
                    val restoreTarget = prevRoute
                    if (restoreTarget != null && restoreTarget != audioRouteManager.currentState()) {
                        Log.i(TAG, "Route-Restore: Restoring route to $restoreTarget")
                        audioRouteManager.applyForState(restoreTarget)
                    }
                }
                audioFocusManager.abandonFocus()
                runCatching { tts?.shutdown() }
            }
            done.complete(Unit)
        }

        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val current = audioRouteManager.currentState()
                if (current == AudioRouteState.LISTENING_BT ||
                    current == AudioRouteState.LISTENING_PHONE ||
                    current == AudioRouteState.THINKING
                ) {
                    Log.w(TAG, "Workflow TTS skipped — Jarvis is $current")
                    showNotification(context, "Workflow hoàn tất", text, isError = false)
                    cleanupSpeech()
                    return@TextToSpeech
                }

                tts?.language = Locale.forLanguageTag("vi-VN")
                tts?.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}
                    override fun onDone(utteranceId: String?) {
                        Log.d(TAG, "TTS utterance completed: $utteranceId")
                        cleanupSpeech()
                    }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        cleanupSpeech()
                    }
                    override fun onError(utteranceId: String?, errorCode: Int) {
                        cleanupSpeech()
                    }
                    override fun onStop(utteranceId: String?, interrupted: Boolean) {
                        cleanupSpeech()
                    }
                })
                audioFocusManager.requestFocus(
                    usage = AudioAttributes.USAGE_ALARM,
                    focusGain = AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
                )
                prevRoute = audioRouteManager.currentState()
                audioRouteManager.applyForState(AudioRouteState.SPEAKING)
                routeChanged = true
                val params = Bundle()
                val id = "workflow_speak_${System.currentTimeMillis()}"
                params.putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, id)
                val result = tts?.speak(text, TextToSpeech.QUEUE_FLUSH, params, id)
                if (result == TextToSpeech.ERROR) {
                    cleanupSpeech()
                }
            } else {
                Log.w(TAG, "TTS initialization failed with status $status")
                cleanupSpeech()
            }
        }

        // Keep BroadcastReceiver alive until TTS completes (bounded to avoid ANR).
        val finished = withTimeoutOrNull(10_000L) { done.await() }
        if (finished == null) {
            Log.w(TAG, "Workflow TTS timed out after 10s; releasing receiver cleanly")
            cleanupSpeech()
        }
    }
}
