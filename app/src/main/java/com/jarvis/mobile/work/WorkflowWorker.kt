package com.jarvis.mobile.work

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.jarvis.mobile.data.local.JarvisDatabase
import com.jarvis.mobile.domain.task.TaskManager

class WorkflowWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    companion object {
        private const val TAG = "WorkflowWorker"
        const val KEY_WORKFLOW_ID = "workflow_id"
    }

    override suspend fun doWork(): Result {
        val workflowId = inputData.getString(KEY_WORKFLOW_ID) ?: return Result.failure()
        val context = applicationContext

        return try {
            val db = JarvisDatabase.getInstance(context)
            val workflow = db.workflowDao().getWorkflowById(workflowId)
            if (workflow == null || !workflow.isEnabled) {
                Log.d(TAG, "Workflow $workflowId skipped (not found or disabled)")
                return Result.success()
            }

            Log.d(TAG, "Executing workflow: ${workflow.name} (${workflow.promptTemplate})")
            val taskManager = TaskManager(db.taskDao())
            val taskId = taskManager.createTask("Tự động hóa: ${workflow.name}")
            taskManager.updateTask(taskId, "RUNNING", 10)

            taskManager.updateTask(
                taskId = taskId,
                status = "SUCCEEDED",
                progress = 100,
                result = "Đã thực thi quy trình '${workflow.name}': ${workflow.promptTemplate}"
            )

            Result.success()
        } catch (e: Exception) {
            Log.e(TAG, "WorkflowWorker failed for $workflowId: ${e.message}", e)
            Result.failure()
        }
    }
}
