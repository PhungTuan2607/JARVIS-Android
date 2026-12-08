package com.jarvis.mobile.data.backup

import com.jarvis.mobile.data.local.entity.ApiUsageEntity
import com.jarvis.mobile.data.local.entity.ChatMessageEntity
import com.jarvis.mobile.data.local.entity.LogEntity
import com.jarvis.mobile.data.local.entity.MemoryEntity
import com.jarvis.mobile.data.local.entity.MemoryEventEntity
import com.jarvis.mobile.data.local.entity.NoteEntity
import com.jarvis.mobile.data.local.entity.ReminderEntity
import com.jarvis.mobile.data.local.entity.SessionEntity
import com.jarvis.mobile.data.local.entity.TodoEntity
import com.jarvis.mobile.data.local.entity.VocabularyEntity
import com.jarvis.mobile.data.local.entity.VoiceProfileEntity
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class BackupData(
    val todos: List<TodoEntity>? = null,
    val notes: List<NoteEntity>? = null,
    val memories: List<MemoryEntity>? = null,
    val logs: List<LogEntity>? = null,
    val vocabulary: List<VocabularyEntity>? = null,
    val voiceProfiles: List<VoiceProfileEntity>? = null,
    val apiUsage: List<ApiUsageEntity>? = null,
    val reminders: List<ReminderEntity>? = null,
    val memoryEvents: List<MemoryEventEntity>? = null,
    val sessions: List<SessionEntity>? = null,
    val messages: List<ChatMessageEntity>? = null
)

object BackupSerializer {

    const val CURRENT_BACKUP_FORMAT = 3
    const val CURRENT_ROOM_SCHEMA_VERSION = 11

    fun serialize(backupData: BackupData, includeLogs: Boolean = false): String {
        val root = JSONObject()
        root.put("backupFormat", CURRENT_BACKUP_FORMAT)
        root.put("roomSchemaVersion", CURRENT_ROOM_SCHEMA_VERSION)

        val dateFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        dateFormat.timeZone = TimeZone.getTimeZone("UTC")
        root.put("exportedAt", dateFormat.format(Date()))

        val dataObj = JSONObject()

        // 1. todos
        backupData.todos?.let { todos ->
            val todosArray = JSONArray()
            todos.forEach {
                todosArray.put(
                    JSONObject()
                        .put("id", it.id)
                        .put("title", it.title)
                        .put("isCompleted", it.isCompleted)
                        .put("createdAt", it.createdAt)
                )
            }
            dataObj.put("todos", todosArray)
        }

        // 2. notes
        backupData.notes?.let { notes ->
            val notesArray = JSONArray()
            notes.forEach {
                notesArray.put(
                    JSONObject()
                        .put("id", it.id)
                        .put("title", it.title)
                        .put("content", it.content)
                        .put("createdAt", it.createdAt)
                )
            }
            dataObj.put("notes", notesArray)
        }

        // 3. memories
        backupData.memories?.let { memories ->
            val memoriesArray = JSONArray()
            memories.forEach {
                memoriesArray.put(
                    JSONObject()
                        .put("key", it.key)
                        .put("value", it.value)
                        .put("type", it.type)
                        .put("confidence", it.confidence.toDouble())
                        .put("source", it.source)
                        .put("tier", it.tier)
                        .put("importance", it.importance.toDouble())
                        .put("supersededBy", it.supersededBy)
                        .put("provenance", it.provenance)
                        .put("provenanceDetail", it.provenanceDetail)
                        .put("updatedAt", it.updatedAt)
                )
            }
            dataObj.put("memories", memoriesArray)
        }

        // 4. vocabulary
        backupData.vocabulary?.let { vocab ->
            val vocabArray = JSONArray()
            vocab.forEach {
                vocabArray.put(
                    JSONObject()
                        .put("term", it.term)
                        .put("spokenForms", it.spokenForms)
                        .put("category", it.category)
                )
            }
            dataObj.put("vocabulary", vocabArray)
        }

        // 5. voice_profiles
        backupData.voiceProfiles?.let { voice ->
            val voiceArray = JSONArray()
            voice.forEach {
                voiceArray.put(
                    JSONObject()
                        .put("id", it.id)
                        .put("name", it.name)
                        .put("speed", it.speed.toDouble())
                        .put("pitch", it.pitch.toDouble())
                        .put("isDefault", it.isDefault)
                )
            }
            dataObj.put("voiceProfiles", voiceArray)
        }

        // 6. reminders
        backupData.reminders?.let { reminders ->
            val remindersArray = JSONArray()
            reminders.forEach {
                remindersArray.put(
                    JSONObject()
                        .put("id", it.id)
                        .put("title", it.title)
                        .put("targetEpochMillis", it.targetEpochMillis)
                        .put("isAlarm", it.isAlarm)
                        .put("isCompleted", it.isCompleted)
                        .put("createdAt", it.createdAt)
                )
            }
            dataObj.put("reminders", remindersArray)
        }

        // 7. memoryEvents
        backupData.memoryEvents?.let { events ->
            val eventsArray = JSONArray()
            events.forEach {
                eventsArray.put(
                    JSONObject()
                        .put("id", it.id)
                        .put("memoryKey", it.memoryKey)
                        .put("action", it.action)
                        .put("reason", it.reason)
                        .put("timestamp", it.timestamp)
                )
            }
            dataObj.put("memoryEvents", eventsArray)
        }

        // 8. sessions
        backupData.sessions?.let { sessions ->
            val sessionsArray = JSONArray()
            sessions.forEach {
                sessionsArray.put(
                    JSONObject()
                        .put("id", it.id)
                        .put("title", it.title)
                        .put("startedAt", it.startedAt)
                        .put("lastAt", it.lastAt)
                        .put("expiresAt", it.expiresAt)
                        .put("titleGenerated", it.titleGenerated)
                )
            }
            dataObj.put("sessions", sessionsArray)
        }

        // 8b. messages
        backupData.messages?.let { messagesList ->
            val msgArray = JSONArray()
            messagesList.forEach {
                msgArray.put(
                    JSONObject()
                        .put("id", it.id)
                        .put("sessionId", it.sessionId)
                        .put("fromUser", it.fromUser)
                        .put("text", it.text)
                        .put("time", it.time)
                )
            }
            dataObj.put("messages", msgArray)
        }

        // 9. apiUsage
        backupData.apiUsage?.let { usageList ->
            val usageArray = JSONArray()
            usageList.forEach {
                usageArray.put(
                    JSONObject()
                        .put("dateStr", it.dateStr)
                        .put("callCount", it.callCount)
                        .put("totalPromptTokens", it.totalPromptTokens)
                        .put("totalThoughtTokens", it.totalThoughtTokens)
                        .put("totalCandidateTokens", it.totalCandidateTokens)
                        .put("totalLatencyMs", it.totalLatencyMs)
                        .put("lastLatencyMs", it.lastLatencyMs)
                        .put("lastGeminiLatencyMs", it.lastGeminiLatencyMs)
                        .put("estimatedCostUsd", it.estimatedCostUsd)
                )
            }
            dataObj.put("apiUsage", usageArray)
        }

        // 10. logs
        if (includeLogs) {
            backupData.logs?.let { logs ->
                val logsArray = JSONArray()
                logs.forEach {
                    logsArray.put(
                        JSONObject()
                            .put("id", it.id)
                            .put("userId", it.userId)
                            .put("action", it.action)
                            .put("details", it.details)
                            .put("riskLevel", it.riskLevel)
                            .put("decision", it.decision)
                            .put("result", it.result)
                            .put("timestamp", it.timestamp)
                    )
                }
                dataObj.put("logs", logsArray)
            }
        }

        root.put("data", dataObj)
        return root.toString(2)
    }

    fun deserialize(jsonString: String): Pair<BackupResult?, BackupData?> {
        val root = try {
            JSONObject(jsonString)
        } catch (_: Exception) {
            return Pair(BackupResult.InvalidFormat, null)
        }

        val backupFormat = root.optInt("backupFormat", -1)
        val roomSchemaVersion = root.optInt("roomSchemaVersion", -1)

        if (backupFormat == -1 || roomSchemaVersion == -1) {
            return Pair(BackupResult.InvalidFormat, null)
        }

        if (backupFormat > CURRENT_BACKUP_FORMAT || roomSchemaVersion > CURRENT_ROOM_SCHEMA_VERSION) {
            return Pair(BackupResult.UnsupportedVersion, null)
        }

        val dataObj = root.optJSONObject("data") ?: return Pair(BackupResult.InvalidFormat, null)

        val todosList = if (dataObj.has("todos")) {
            val list = mutableListOf<TodoEntity>()
            val array = dataObj.optJSONArray("todos")
            if (array != null) {
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    list.add(
                        TodoEntity(
                            id = item.optLong("id", 0L),
                            title = item.optString("title"),
                            isCompleted = item.optBoolean("isCompleted", false),
                            createdAt = item.optLong("createdAt", System.currentTimeMillis())
                        )
                    )
                }
            }
            list
        } else null

        val notesList = if (dataObj.has("notes")) {
            val list = mutableListOf<NoteEntity>()
            val array = dataObj.optJSONArray("notes")
            if (array != null) {
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    list.add(
                        NoteEntity(
                            id = item.optLong("id", 0L),
                            title = item.optString("title"),
                            content = item.optString("content"),
                            createdAt = item.optLong("createdAt", System.currentTimeMillis())
                        )
                    )
                }
            }
            list
        } else null

        val memoriesList = if (dataObj.has("memories")) {
            val list = mutableListOf<MemoryEntity>()
            val array = dataObj.optJSONArray("memories")
            if (array != null) {
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    val key = item.optString("key")
                    if (key.isNotBlank()) {
                        list.add(
                            MemoryEntity(
                                key = key,
                                value = item.optString("value"),
                                type = item.optString("type", "fact").ifBlank { "fact" },
                                confidence = item.optDouble("confidence", 0.9).toFloat().coerceIn(0f, 1f),
                                source = item.optString("source", "user_stated").ifBlank { "user_stated" },
                                tier = item.optString("tier", "core").ifBlank { "core" },
                                importance = item.optDouble("importance", 0.5).toFloat().coerceIn(0f, 1f),
                                supersededBy = item.optString("supersededBy", ""),
                                provenance = item.optString("provenance", "user_stated").ifBlank { "user_stated" },
                                provenanceDetail = item.optString("provenanceDetail", ""),
                                updatedAt = item.optLong("updatedAt", System.currentTimeMillis())
                            )
                        )
                    }
                }
            }
            list
        } else null

        val vocabList = if (dataObj.has("vocabulary")) {
            val list = mutableListOf<VocabularyEntity>()
            val array = dataObj.optJSONArray("vocabulary")
            if (array != null) {
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    val term = item.optString("term")
                    if (term.isNotBlank()) {
                        list.add(
                            VocabularyEntity(
                                term = term,
                                spokenForms = item.optString("spokenForms"),
                                category = item.optString("category", "general")
                            )
                        )
                    }
                }
            }
            list
        } else null

        val voiceList = if (dataObj.has("voiceProfiles")) {
            val list = mutableListOf<VoiceProfileEntity>()
            val array = dataObj.optJSONArray("voiceProfiles")
            if (array != null) {
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    val id = item.optString("id", "default")
                    list.add(
                        VoiceProfileEntity(
                            id = id,
                            name = item.optString("name", "Mặc định"),
                            speed = item.optDouble("speed", 1.0).toFloat(),
                            pitch = item.optDouble("pitch", 1.0).toFloat(),
                            isDefault = item.optBoolean("isDefault", true)
                        )
                    )
                }
            }
            list
        } else null

        val logsList = if (dataObj.has("logs")) {
            val list = mutableListOf<LogEntity>()
            val array = dataObj.optJSONArray("logs")
            if (array != null) {
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    list.add(
                        LogEntity(
                            id = item.optLong("id", 0L),
                            userId = item.optString("userId", "master"),
                            action = item.optString("action"),
                            details = item.optString("details"),
                            riskLevel = item.optInt("riskLevel", 0),
                            decision = item.optString("decision", "ALLOWED"),
                            result = item.optString("result"),
                            timestamp = item.optLong("timestamp", System.currentTimeMillis())
                        )
                    )
                }
            }
            list
        } else null

        val remindersList = if (dataObj.has("reminders")) {
            val list = mutableListOf<ReminderEntity>()
            val array = dataObj.optJSONArray("reminders")
            if (array != null) {
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    list.add(
                        ReminderEntity(
                            id = item.optLong("id", 0L),
                            title = item.optString("title"),
                            targetEpochMillis = item.optLong("targetEpochMillis", 0L),
                            isAlarm = item.optBoolean("isAlarm", false),
                            isCompleted = item.optBoolean("isCompleted", false),
                            createdAt = item.optLong("createdAt", System.currentTimeMillis())
                        )
                    )
                }
            }
            list
        } else null

        val memoryEventsList = if (dataObj.has("memoryEvents")) {
            val list = mutableListOf<MemoryEventEntity>()
            val array = dataObj.optJSONArray("memoryEvents")
            if (array != null) {
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    list.add(
                        MemoryEventEntity(
                            id = item.optLong("id", 0L),
                            memoryKey = item.optString("memoryKey"),
                            action = item.optString("action"),
                            reason = item.optString("reason", ""),
                            timestamp = item.optLong("timestamp", System.currentTimeMillis())
                        )
                    )
                }
            }
            list
        } else null

        val sessionsList = if (dataObj.has("sessions")) {
            val list = mutableListOf<SessionEntity>()
            val array = dataObj.optJSONArray("sessions")
            if (array != null) {
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    list.add(
                        SessionEntity(
                            id = item.optLong("id", 0L),
                            title = item.optString("title"),
                            startedAt = item.optLong("startedAt", System.currentTimeMillis()),
                            lastAt = item.optLong("lastAt", System.currentTimeMillis()),
                            expiresAt = item.optLong("expiresAt", System.currentTimeMillis()),
                            titleGenerated = item.optBoolean("titleGenerated", false)
                        )
                    )
                }
            }
            list
        } else null

        val messagesList = if (dataObj.has("messages")) {
            val list = mutableListOf<ChatMessageEntity>()
            val array = dataObj.optJSONArray("messages")
            if (array != null) {
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    list.add(
                        ChatMessageEntity(
                            id = item.optLong("id", 0L),
                            sessionId = item.optLong("sessionId", 0L),
                            fromUser = item.optBoolean("fromUser", true),
                            text = item.optString("text", ""),
                            time = item.optLong("time", System.currentTimeMillis())
                        )
                    )
                }
            }
            list
        } else null

        val apiUsageList = if (dataObj.has("apiUsage")) {
            val list = mutableListOf<ApiUsageEntity>()
            val array = dataObj.optJSONArray("apiUsage")
            if (array != null) {
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    val dateStr = item.optString("dateStr")
                    if (dateStr.isNotBlank()) {
                        list.add(
                            ApiUsageEntity(
                                dateStr = dateStr,
                                callCount = item.optInt("callCount", 0),
                                totalPromptTokens = item.optInt("totalPromptTokens", 0),
                                totalThoughtTokens = item.optInt("totalThoughtTokens", 0),
                                totalCandidateTokens = item.optInt("totalCandidateTokens", 0),
                                totalLatencyMs = item.optLong("totalLatencyMs", 0L),
                                lastLatencyMs = item.optLong("lastLatencyMs", 0L),
                                lastGeminiLatencyMs = item.optLong("lastGeminiLatencyMs", 0L),
                                estimatedCostUsd = item.optDouble("estimatedCostUsd", 0.0)
                            )
                        )
                    }
                }
            }
            list
        } else null

        val backupData = BackupData(
            todos = todosList,
            notes = notesList,
            memories = memoriesList,
            logs = logsList,
            vocabulary = vocabList,
            voiceProfiles = voiceList,
            apiUsage = apiUsageList,
            reminders = remindersList,
            memoryEvents = memoryEventsList,
            sessions = sessionsList,
            messages = messagesList
        )

        return Pair(null, backupData)
    }
}
