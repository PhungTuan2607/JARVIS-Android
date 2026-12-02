package com.jarvis.mobile.voice.service

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Background Task Queue & Proactive Notification Manager (Section 3.5 of JARVIS_PROJECT.md).
 * Executes long-running tasks asynchronously and notifies user proactively via TTS upon completion.
 */
class BackgroundTaskQueue(
    private val scope: CoroutineScope = CoroutineScope(Dispatchers.IO)
) {

    data class BackgroundTask(
        val id: String,
        val description: String,
        val taskBlock: suspend () -> String
    )

    private fun safeLog(msg: String) {
        runCatching { Log.i("BackgroundTaskQueue", msg) }
    }

    fun enqueueTask(
        task: BackgroundTask,
        onStarted: (String) -> Unit,
        onCompleted: (result: String) -> Unit
    ) {
        safeLog("Enqueuing background task id=${task.id} desc='${task.description}'")
        onStarted("Đang thực hiện công việc nền '${task.description}'. Tôi sẽ thông báo khi hoàn thành.")

        scope.launch {
            try {
                val result = task.taskBlock()
                safeLog("Completed background task id=${task.id} result='$result'")
                withContext(Dispatchers.Main) {
                    onCompleted(result)
                }
            } catch (e: Exception) {
                safeLog("Error executing background task id=${task.id}: ${e.message}")
                withContext(Dispatchers.Main) {
                    onCompleted("Công việc nền '${task.description}' gặp lỗi: ${e.message}")
                }
            }
        }
    }
}
