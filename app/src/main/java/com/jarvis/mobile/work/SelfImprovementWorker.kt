package com.jarvis.mobile.work

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.jarvis.mobile.data.local.JarvisDatabase
import com.jarvis.mobile.domain.health.HealthMonitor
import com.jarvis.mobile.domain.health.ProposalGenerator

class SelfImprovementWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    companion object {
        private const val TAG = "SelfImprovementWorker"
    }

    override suspend fun doWork(): Result {
        Log.d(TAG, "Bắt đầu SelfImprovementWorker...")
        return try {
            val db = JarvisDatabase.getInstance(applicationContext)
            val healthMonitor = HealthMonitor(applicationContext, db)

            val snapshot = healthMonitor.collectSnapshot()
            Log.d(TAG, "Health Snapshot: status=${snapshot.healthStatus}, battery=${snapshot.batteryPercent}%, errorRate=${snapshot.errorRate}")

            val gaps = healthMonitor.detectCapabilityGaps()
            Log.d(TAG, "Phát hiện ${gaps.size} capability gaps.")

            if (gaps.isNotEmpty()) {
                val proposalGenerator = ProposalGenerator(healthMonitor, null, db.improvementProposalDao())
                val proposals = proposalGenerator.generateProposals(gaps)
                Log.d(TAG, "Đã tạo ${proposals.size} đề xuất cải tiến (status=PENDING).")
            }

            Result.success()
        } catch (e: Exception) {
            Log.e(TAG, "SelfImprovementWorker failed: ${e.message}", e)
            Result.retry()
        }
    }
}
