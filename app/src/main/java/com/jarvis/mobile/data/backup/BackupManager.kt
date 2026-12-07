package com.jarvis.mobile.data.backup

import androidx.room.withTransaction
import com.jarvis.mobile.data.local.JarvisDatabase
import com.jarvis.mobile.data.local.entity.VoiceProfileEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import javax.crypto.AEADBadTagException

class BackupManager(
    private val db: JarvisDatabase
) {

    suspend fun exportBackup(password: String, includeLogs: Boolean = false): ByteArray {
        return withContext(Dispatchers.IO) {
            val todos = db.todoDao().getAll().first()
            val notes = db.noteDao().getAll().first()
            val memories = db.memoryDao().getAll()
            val vocabulary = db.vocabularyDao().getAll()
            val voiceProfiles = db.voiceProfileDao().getAll()
            val apiUsage = db.apiUsageDao().getAll()
            val reminders = db.reminderDao().getAll().first()
            val memoryEvents = db.memoryEventDao().getAll()
            val sessions = db.chatDao().getAllSessions()
            val messages = db.chatDao().getAllMessages()
            val logs = if (includeLogs) db.logDao().getAll() else null

            val backupData = BackupData(
                todos = todos,
                notes = notes,
                memories = memories,
                logs = logs,
                vocabulary = vocabulary,
                voiceProfiles = voiceProfiles,
                apiUsage = apiUsage,
                reminders = reminders,
                memoryEvents = memoryEvents,
                sessions = sessions,
                messages = messages
            )

            val jsonString = BackupSerializer.serialize(backupData, includeLogs)
            BackupCipher.encrypt(jsonString, password)
        }
    }

    suspend fun importBackup(encryptedBytes: ByteArray, password: String): BackupResult {
        return withContext(Dispatchers.IO) {
            val jsonString = try {
                BackupCipher.decrypt(encryptedBytes, password)
            } catch (_: AEADBadTagException) {
                return@withContext BackupResult.WrongPassword
            } catch (e: IllegalArgumentException) {
                val msg = e.message ?: ""
                if (msg.contains("magic", ignoreCase = true) || msg.contains("header", ignoreCase = true) || msg.contains("bản rõ", ignoreCase = true)) {
                    return@withContext BackupResult.InvalidFormat
                }
                return@withContext BackupResult.WrongPassword
            } catch (_: Exception) {
                return@withContext BackupResult.InvalidFormat
            }

            val (errorResult, backupData) = BackupSerializer.deserialize(jsonString)
            if (errorResult != null) {
                return@withContext errorResult
            }

            if (backupData == null) {
                return@withContext BackupResult.InvalidFormat
            }

            try {
                db.withTransaction {
                    if (backupData.todos != null) {
                        db.todoDao().clearAll()
                        backupData.todos.forEach { db.todoDao().insert(it) }
                    }
                    if (backupData.notes != null) {
                        db.noteDao().clearAll()
                        backupData.notes.forEach { db.noteDao().insert(it) }
                    }
                    if (backupData.memories != null) {
                        db.memoryDao().clearAll()
                        backupData.memories.forEach { db.memoryDao().upsert(it) }
                    }
                    if (backupData.vocabulary != null) {
                        db.vocabularyDao().clearAll()
                        backupData.vocabulary.forEach { db.vocabularyDao().insert(it) }
                    }
                    if (backupData.voiceProfiles != null) {
                        db.voiceProfileDao().clearAll()
                        backupData.voiceProfiles.forEach { db.voiceProfileDao().insert(it) }
                        val profiles = db.voiceProfileDao().getAll()
                        if (profiles.none { it.isDefault }) {
                            db.voiceProfileDao().insert(
                                VoiceProfileEntity(
                                    id = "default",
                                    name = "Mặc định",
                                    speed = 1.0f,
                                    pitch = 1.0f,
                                    isDefault = true
                                )
                            )
                        }
                    }
                    if (backupData.logs != null) {
                        db.logDao().clearAll()
                        backupData.logs.forEach { db.logDao().insert(it) }
                    }
                    if (backupData.apiUsage != null) {
                        db.apiUsageDao().clearAll()
                        backupData.apiUsage.forEach { db.apiUsageDao().upsert(it) }
                    }
                    if (backupData.reminders != null) {
                        db.reminderDao().clearAll()
                        backupData.reminders.forEach { db.reminderDao().insert(it) }
                    }
                    if (backupData.memoryEvents != null) {
                        db.memoryEventDao().clearAll()
                        backupData.memoryEvents.forEach { db.memoryEventDao().insert(it) }
                    }
                    if (backupData.sessions != null) {
                        backupData.sessions.forEach { db.chatDao().insertSession(it) }
                    }
                    if (backupData.messages != null) {
                        db.chatDao().clearAllMessages()
                        backupData.messages.forEach { db.chatDao().insertMessage(it) }
                    }
                }

                val counts = mapOf(
                    "todos" to (backupData.todos?.size ?: 0),
                    "notes" to (backupData.notes?.size ?: 0),
                    "memories" to (backupData.memories?.size ?: 0),
                    "vocabulary" to (backupData.vocabulary?.size ?: 0),
                    "voiceProfiles" to (backupData.voiceProfiles?.size ?: 0),
                    "apiUsage" to (backupData.apiUsage?.size ?: 0),
                    "reminders" to (backupData.reminders?.size ?: 0),
                    "memoryEvents" to (backupData.memoryEvents?.size ?: 0),
                    "sessions" to (backupData.sessions?.size ?: 0),
                    "messages" to (backupData.messages?.size ?: 0),
                    "logs" to (backupData.logs?.size ?: 0)
                )
                BackupResult.Success(counts)
            } catch (e: Exception) {
                BackupResult.Error("Lỗi ghi dữ liệu vào Database: ${e.message ?: "Lỗi không xác định"}")
            }
        }
    }
}
