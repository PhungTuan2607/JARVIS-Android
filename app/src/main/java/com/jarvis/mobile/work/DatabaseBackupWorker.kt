package com.jarvis.mobile.work

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.jarvis.mobile.data.local.JarvisDatabase
import com.jarvis.mobile.data.local.SpeakersDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class DatabaseBackupWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val backupRoot = applicationContext.getExternalFilesDir("backups")
            ?: return@withContext Result.retry()
        val timestamp = SimpleDateFormat("yyyy-MM-dd_HH-mm", Locale.US).format(Date())
        val backupDir = File(backupRoot, timestamp)

        try {
            val mainDb = JarvisDatabase.getInstance(applicationContext)
            val speakersDb = SpeakersDatabase.getInstance(applicationContext)

            // Flush committed WAL pages before copying a consistent main database snapshot.
            runCatching { mainDb.openHelper.writableDatabase.query("PRAGMA wal_checkpoint(TRUNCATE)").close() }
                .onFailure { Log.w(TAG, "Main DB WAL checkpoint before backup failed", it) }
            runCatching { speakersDb.openHelper.writableDatabase.query("PRAGMA wal_checkpoint(TRUNCATE)").close() }
                .onFailure { Log.w(TAG, "Speakers DB WAL checkpoint before backup failed", it) }

            if (!backupDir.mkdirs() && !backupDir.isDirectory) {
                throw IllegalStateException("Could not create backup directory: $backupDir")
            }

            val databaseNames = listOf("jarvis_database", "speakers.db")
            for (name in databaseNames) {
                val dbFile = applicationContext.getDatabasePath(name)
                copyIfPresent(dbFile, backupDir)
                copyIfPresent(File(dbFile.parentFile, "$name-wal"), backupDir)
                copyIfPresent(File(dbFile.parentFile, "$name-shm"), backupDir)
            }

            // Checkpoint again after the file copies as a final cleanup attempt.
            runCatching { mainDb.openHelper.writableDatabase.query("PRAGMA wal_checkpoint(TRUNCATE)").close() }
                .onFailure { Log.w(TAG, "Main DB WAL checkpoint after backup failed", it) }

            pruneBackups(backupRoot, keep = 7)
            Log.i(TAG, "Database backup completed: $backupDir")
            Result.success()
        } catch (e: Exception) {
            Log.e(TAG, "Database backup failed", e)
            backupDir.deleteRecursively()
            Result.retry()
        }
    }

    private fun copyIfPresent(source: File, destination: File) {
        if (!source.isFile || source.length() == 0L) return
        source.copyTo(File(destination, source.name), overwrite = true)
    }

    private fun pruneBackups(root: File, keep: Int) {
        root.listFiles()?.filter(File::isDirectory)?.sortedByDescending(File::getName)
            ?.drop(keep)?.forEach { old ->
                if (!old.deleteRecursively()) Log.w(TAG, "Could not remove old backup: $old")
            }
    }

    companion object {
        private const val TAG = "DatabaseBackup"
    }
}
