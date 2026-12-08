package com.jarvis.mobile.data

import com.jarvis.mobile.data.backup.BackupData
import com.jarvis.mobile.data.backup.BackupResult
import com.jarvis.mobile.data.backup.BackupSerializer
import com.jarvis.mobile.data.local.entity.LogEntity
import com.jarvis.mobile.data.local.entity.MemoryEntity
import com.jarvis.mobile.data.local.entity.NoteEntity
import com.jarvis.mobile.data.local.entity.TodoEntity
import com.jarvis.mobile.data.local.entity.VocabularyEntity
import com.jarvis.mobile.data.local.entity.VoiceProfileEntity
import com.jarvis.mobile.policy.Decision
import com.jarvis.mobile.policy.PolicyEngine
import com.jarvis.mobile.policy.RiskLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DatabaseAndBackupTest {

    @Test
    fun backupSerializerRoundTripAllSixTables() {
        val originalData = BackupData(
            todos = listOf(TodoEntity(id = 1L, title = "Task 1", isCompleted = false, createdAt = 1000L)),
            notes = listOf(NoteEntity(id = 2L, title = "Note 1", content = "Content 1", createdAt = 2000L)),
            memories = listOf(MemoryEntity(key = "k1", value = "v1", updatedAt = 3000L)),
            vocabulary = listOf(VocabularyEntity(term = "Laravel", spokenForms = "la ra ven", category = "tech")),
            voiceProfiles = listOf(VoiceProfileEntity(id = "default", name = "Mặc định", speed = 1.2f, pitch = 0.9f, isDefault = true)),
            logs = listOf(LogEntity(id = 3L, userId = "master", action = "test", details = "d", riskLevel = 0, decision = "ALLOWED", result = "r", timestamp = 4000L))
        )

        val json = BackupSerializer.serialize(originalData, includeLogs = true)
        val (error, deserialized) = BackupSerializer.deserialize(json)

        assertNull(error)
        assertNotNull(deserialized)
        assertEquals(1, deserialized!!.todos?.size)
        assertEquals(1, deserialized.notes?.size)
        assertEquals(1, deserialized.memories?.size)
        assertEquals(1, deserialized.vocabulary?.size)
        assertEquals(1, deserialized.voiceProfiles?.size)
        assertEquals(1, deserialized.logs?.size)
        assertEquals("Laravel", deserialized.vocabulary!![0].term)
        assertEquals(1.2f, deserialized.voiceProfiles!![0].speed, 0.01f)
    }

    @Test
    fun backupSerializerImportFormatOneWithoutLogs() {
        val formatOneJson = """
            {
              "backupFormat": 1,
              "roomSchemaVersion": 1,
              "exportedAt": "2026-11-25T20:00:00Z",
              "data": {
                "todos": [{"id": 1, "title": "Old Task", "isCompleted": false, "createdAt": 5000}],
                "notes": [],
                "memories": [{"key": "oldKey", "value": "oldVal", "updatedAt": 6000}]
              }
            }
        """.trimIndent()

        val (error, deserialized) = BackupSerializer.deserialize(formatOneJson)

        assertNull(error)
        assertNotNull(deserialized)
        assertEquals(1, deserialized!!.todos?.size)
        assertEquals("Old Task", deserialized.todos!![0].title)
        assertNull(deserialized.logs) // Logs table absent in file -> null
        assertNull(deserialized.vocabulary) // Vocabulary table absent -> null
    }

    @Test
    fun backupSerializerPreservesMemoryProvenanceAndDefaultsOldBackups() {
        val webMemory = MemoryEntity(
            key = "web_fact",
            value = "Information from web",
            provenance = "web",
            provenanceDetail = "https://example.com/info"
        )
        val originalData = BackupData(memories = listOf(webMemory))
        val json = BackupSerializer.serialize(originalData)
        val (error, deserialized) = BackupSerializer.deserialize(json)

        assertNull(error)
        assertNotNull(deserialized)
        assertEquals("web", deserialized!!.memories!![0].provenance)
        assertEquals("https://example.com/info", deserialized.memories!![0].provenanceDetail)

        // Legacy format / version 10 backup without provenance
        val oldBackupJson = """
            {
              "backupFormat": 3,
              "roomSchemaVersion": 10,
              "exportedAt": "2026-11-25T20:00:00Z",
              "data": {
                "memories": [{"key": "legacyKey", "value": "legacyVal", "updatedAt": 6000}]
              }
            }
        """.trimIndent()
        val (oldError, oldDeserialized) = BackupSerializer.deserialize(oldBackupJson)
        assertNull(oldError)
        assertNotNull(oldDeserialized)
        assertEquals("user_stated", oldDeserialized!!.memories!![0].provenance)
        assertEquals("", oldDeserialized.memories!![0].provenanceDetail)
    }

    @Test
    fun policyEngineEvaluatesConfirmationsCorrectly() {
        val engine = PolicyEngine()

        assertEquals(RiskLevel.LEVEL_0_VIEW, engine.getRiskLevel("get_weather"))
        assertEquals(RiskLevel.LEVEL_0_VIEW, engine.getRiskLevel("get_current_time"))
        assertEquals(RiskLevel.LEVEL_1_MILD, engine.getRiskLevel("set_reminder"))
        assertEquals(RiskLevel.LEVEL_1_MILD, engine.getRiskLevel("set_alarm"))
        assertEquals(RiskLevel.LEVEL_2_SENSITIVE, engine.getRiskLevel("forget_memory"))
        assertEquals(RiskLevel.LEVEL_2_SENSITIVE, engine.getRiskLevel("delete_todo"))

        assertEquals(Decision.CONFIRM_REQUIRED, engine.evaluate("forget_memory", isOwner = true, isConfirmedArg = false, hasSessionConfirmation = false))
        assertEquals(Decision.ALLOW, engine.evaluate("forget_memory", isOwner = true, isConfirmedArg = true, hasSessionConfirmation = true))
    }
}
