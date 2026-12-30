package com.jarvis.mobile.work

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.jarvis.mobile.JarvisApplication
import com.jarvis.mobile.data.local.JarvisDatabase
import com.jarvis.mobile.data.repository.ChatRepositoryImpl
import com.jarvis.mobile.data.repository.MemoryRepositoryImpl

class CleanupWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    companion object {
        private const val TAG = "CleanupWorker"
    }

    override suspend fun doWork(): Result {
        Log.d(TAG, "Bắt đầu cleanup...")
        return try {
            val appContainer = (applicationContext as? JarvisApplication)?.container
            val db = appContainer?.database ?: JarvisDatabase.getInstance(applicationContext)
            val chatRepo = appContainer?.chatRepository ?: ChatRepositoryImpl(db)
            val memoryRepo = appContainer?.memoryRepository ?: MemoryRepositoryImpl(db)

            val cleanupResult = chatRepo.cleanupExpiredData()
            val deletedMemories = memoryRepo.applyRetentionPolicy()

            Log.d(
                TAG,
                "Chi tiết cleanup: ${cleanupResult.deletedLogs} logs, ${cleanupResult.deletedMessages} messages, " +
                    "${cleanupResult.deletedSessions} sessions, ${cleanupResult.deletedQuickCalls} quickCalls, " +
                    "$deletedMemories memories"
            )
            Log.d(
                TAG,
                "Cleanup xong. Đã xóa: ${cleanupResult.deletedLogs} logs, ${cleanupResult.deletedMessages} messages, $deletedMemories memories"
            )
            Result.success()
        } catch (e: Exception) {
            Log.e(TAG, "CleanupWorker failed: ${e.message}", e)
            Result.retry()
        }
    }
}
