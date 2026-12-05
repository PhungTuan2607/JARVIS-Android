package com.jarvis.mobile.data.backup

import com.jarvis.mobile.data.local.entity.LogEntity
import com.jarvis.mobile.data.local.entity.MemoryEntity
import com.jarvis.mobile.data.local.entity.NoteEntity
import com.jarvis.mobile.data.local.entity.TodoEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.crypto.AEADBadTagException

class BackupManagerTest {

    private val sampleData = BackupData(
        todos = listOf(
            TodoEntity(id = 1L, title = "Mua sữa", isCompleted = false, createdAt = 1000L),
            TodoEntity(id = 2L, title = "Học Kotlin", isCompleted = true, createdAt = 2000L)
        ),
        notes = listOf(
            NoteEntity(id = 1L, title = "Ý tưởng", content = "Nội dung ghi chú", createdAt = 1000L)
        ),
        memories = listOf(
            MemoryEntity(key = "so_thich", value = "Cà phê không đường", updatedAt = 1000L)
        ),
        logs = listOf(
            LogEntity(id = 1L, userId = "master", action = "add_todo", details = "Mua sữa", riskLevel = 1, decision = "ALLOWED", result = "OK", timestamp = 1000L)
        )
    )

    private val password = "StrongPassword123!"

    @Test
    fun roundTripSerializationAndEncryptionMaintainsData() {
        val json = BackupSerializer.serialize(sampleData, includeLogs = true)
        val encrypted = BackupCipher.encrypt(json, password)
        val decryptedJson = BackupCipher.decrypt(encrypted, password)

        val (err, deserialized) = BackupSerializer.deserialize(decryptedJson)

        assertEquals(null, err)
        assertNotNull(deserialized)
        val todos = requireNotNull(deserialized!!.todos)
        val notes = requireNotNull(deserialized.notes)
        val memories = requireNotNull(deserialized.memories)
        val logs = requireNotNull(deserialized.logs)

        assertEquals(2, todos.size)
        assertEquals("Mua sữa", todos[0].title)
        assertEquals(1, notes.size)
        assertEquals("Nội dung ghi chú", notes[0].content)
        assertEquals(1, memories.size)
        assertEquals("Cà phê không đường", memories[0].value)
        assertEquals(1, logs.size)
    }

    @Test
    fun wrongPasswordFailsDecryption() {
        val json = BackupSerializer.serialize(sampleData, includeLogs = false)
        val encrypted = BackupCipher.encrypt(json, password)

        try {
            BackupCipher.decrypt(encrypted, "WrongPassword!")
            assertTrue("Expected exception on wrong password", false)
        } catch (e: Exception) {
            assertTrue(e is AEADBadTagException || e is IllegalArgumentException)
        }
    }

    @Test
    fun tamperedEncryptedDataFails() {
        val json = BackupSerializer.serialize(sampleData, includeLogs = false)
        val encrypted = BackupCipher.encrypt(json, password)

        // Flip last byte
        val tampered = encrypted.copyOf()
        tampered[tampered.size - 1] = (tampered[tampered.size - 1].toInt() xor 0xFF).toByte()

        try {
            BackupCipher.decrypt(tampered, password)
            assertTrue("Expected exception on tampered data", false)
        } catch (e: Exception) {
            assertTrue(e is AEADBadTagException || e is IllegalArgumentException)
        }
    }

    @Test
    fun unsupportedVersionIsRejected() {
        val futureJson = """
            {
              "backupFormat": 99,
              "roomSchemaVersion": 99,
              "exportedAt": "2026-11-25T22:00:00Z",
              "data": { "todos": [], "notes": [], "memories": [], "logs": [] }
            }
        """.trimIndent()

        val (err, deserialized) = BackupSerializer.deserialize(futureJson)
        assertEquals(BackupResult.UnsupportedVersion, err)
        assertEquals(null, deserialized)
    }

    @Test
    fun backupPayloadDoesNotContainApiKeyOrSecrets() {
        val json = BackupSerializer.serialize(sampleData, includeLogs = true)

        assertFalse(json.contains("AIzaSy")) // Common Google API Key prefix
        assertFalse(json.contains("GEMINI_API_KEY"))
        assertFalse(json.contains("apiKey"))
    }

    @Test
    fun legacyFormat1AndFormat2Compatibility() {
        val format1Json = """
            {
              "backupFormat": 1,
              "roomSchemaVersion": 8,
              "exportedAt": "2026-11-25T22:00:00Z",
              "data": {
                "todos": [{"id":1, "title":"Thử nghiệm 1", "isCompleted":false, "createdAt":1000}],
                "notes": [],
                "memories": []
              }
            }
        """.trimIndent()

        val (err, deserialized) = BackupSerializer.deserialize(format1Json)
        assertEquals(null, err)
        assertNotNull(deserialized)
        val todos = requireNotNull(deserialized!!.todos)
        assertEquals(1, todos.size)
        assertEquals("Thử nghiệm 1", todos[0].title)
        assertEquals(null, deserialized.messages)
        assertEquals(null, deserialized.memoryEvents)
    }
}
