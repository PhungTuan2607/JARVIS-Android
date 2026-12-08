package com.jarvis.mobile.work

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.jarvis.mobile.data.local.JarvisDatabase
import com.jarvis.mobile.data.repository.ChatRepositoryImpl

class CleanupWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    companion object {
        private const val TAG = "CleanupWorker"
    }

    override suspend fun doWork(): Result {
        return try {
            val db = JarvisDatabase.getInstance(applicationContext)
            val chatRepo = ChatRepositoryImpl(db)
            val (deletedSessions, deletedQuickCalls) = chatRepo.cleanupExpiredData()
            Log.i(TAG, "Cleanup completed: $deletedSessions sessions removed, $deletedQuickCalls quick calls removed.")
            Result.success()
        } catch (e: Exception) {
            Log.e(TAG, "CleanupWorker failed: ${e.message}", e)
            Result.retry()
        }
    }
}
