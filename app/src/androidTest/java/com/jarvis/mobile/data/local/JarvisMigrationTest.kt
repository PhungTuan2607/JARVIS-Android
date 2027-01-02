package com.jarvis.mobile.data.local

import android.database.sqlite.SQLiteDatabase
import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.jarvis.mobile.data.security.DatabasePassphraseManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class JarvisMigrationTest {

    private val TEST_DB = "migration-test"

    @get:Rule
    val helper: MigrationTestHelper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        JarvisDatabase::class.java
    )

    @Test
    fun migrate1To10All() {
        helper.createDatabase(TEST_DB, 1).apply {
            execSQL("INSERT INTO todos (id, title, isCompleted, createdAt) VALUES (1, 'Sample Task v1', 0, 1000)")
            execSQL("INSERT INTO notes (id, title, content, createdAt) VALUES (1, 'Note v1', 'Content v1', 1000)")
            execSQL("INSERT INTO memories (key, value, updatedAt) VALUES ('key1', 'val1', 1000)")
            execSQL("INSERT INTO vocabulary (term, spokenForms, category) VALUES ('Kotlin', 'co t lin', 'tech')")
            close()
        }

        val db = helper.runMigrationsAndValidate(
            TEST_DB, 10, true,
            JarvisDatabase.MIGRATION_1_2,
            JarvisDatabase.MIGRATION_2_3,
            JarvisDatabase.MIGRATION_3_4,
            JarvisDatabase.MIGRATION_4_5,
            JarvisDatabase.MIGRATION_5_6,
            JarvisDatabase.MIGRATION_6_7,
            JarvisDatabase.MIGRATION_7_8,
            JarvisDatabase.MIGRATION_8_9,
            JarvisDatabase.MIGRATION_9_10
        )

        val todoCursor = db.query("SELECT title FROM todos WHERE id = 1")
        assertTrue(todoCursor.moveToFirst())
        assertEquals("Sample Task v1", todoCursor.getString(0))
        todoCursor.close()

        val memCursor = db.query("SELECT value FROM memories WHERE key = 'key1'")
        assertTrue(memCursor.moveToFirst())
        assertEquals("val1", memCursor.getString(0))
        memCursor.close()

        val vocabCursor = db.query("SELECT term FROM vocabulary WHERE term = 'Kotlin'")
        assertTrue(vocabCursor.moveToFirst())
        assertEquals("Kotlin", vocabCursor.getString(0))
        vocabCursor.close()
    }

    @Test
    fun testPlaintextToSQLCipherEncryptionMigration() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dbName = "test_sqlcipher_migration.db"
        val dbFile = context.getDatabasePath(dbName)
        if (dbFile.exists()) dbFile.delete()

        // Create plaintext SQLite database
        val plainDb = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        plainDb.execSQL("CREATE TABLE sample (id INTEGER PRIMARY KEY, name TEXT)")
        plainDb.execSQL("INSERT INTO sample VALUES (1, 'JARVIS')")
        plainDb.version = 1
        plainDb.close()

        val passphrase = DatabasePassphraseManager.getOrCreatePassphrase(context)
        DatabasePassphraseManager.migratePlaintextToEncryptedIfNeeded(context, dbName, passphrase)

        // Do not probe by opening the encrypted file with platform SQLiteDatabase: its default
        // corruption handler can rename/delete ciphertext as ".corrupt". Check the header.
        val header = ByteArray(16)
        val headerBytes = dbFile.inputStream().use { it.read(header) }
        assertEquals(16, headerBytes)
        assertFalse(
            "SQLCipher database must not have the plaintext SQLite header",
            header.contentEquals("SQLite format 3\u0000".toByteArray(Charsets.US_ASCII))
        )

        // Verify SQLCipher can open with passphrase
        System.loadLibrary("sqlcipher")
        val passStr = String(passphrase, Charsets.UTF_8)
        val nullFactory: net.zetetic.database.sqlcipher.SQLiteDatabase.CursorFactory? = null
        val encryptedDb = net.zetetic.database.sqlcipher.SQLiteDatabase.openDatabase(
            dbFile.absolutePath,
            passStr,
            nullFactory,
            net.zetetic.database.sqlcipher.SQLiteDatabase.OPEN_READONLY,
            null
        )
        val cursor = encryptedDb.rawQuery("SELECT name FROM sample WHERE id = 1", null)
        assertTrue(cursor.moveToFirst())
        assertEquals("JARVIS", cursor.getString(0))
        cursor.close()
        encryptedDb.close()
        dbFile.delete()
    }

    @Test
    fun migrate26To27PreservesLegacyMemoriesAsUnscoped() {
        val dbName = "migration-26-27"
        helper.createDatabase(dbName, 26).apply {
            execSQL(
                """
                INSERT INTO memories
                    (key, value, type, confidence, source, tier, importance, supersededBy,
                     provenance, provenanceDetail, updatedAt, happenedAt, expiresAt,
                     lastAccessedAt, accessCount)
                VALUES
                    ('legacyKey', 'legacyValue', 'fact', 0.9, 'user_stated', 'core', 0.8, '',
                     'user_stated', '', 1000, NULL, NULL, 1000, 0)
                """.trimIndent()
            )
            close()
        }

        val db = helper.runMigrationsAndValidate(
            dbName,
            27,
            true,
            JarvisDatabase.MIGRATION_26_27
        )
        db.query("SELECT key, value, ownerId FROM memories WHERE key = 'legacyKey'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("legacyKey", cursor.getString(0))
            assertEquals("legacyValue", cursor.getString(1))
            assertTrue(cursor.isNull(2))
        }
        db.query("PRAGMA table_info(memories)").use { cursor ->
            val ownerColumn = cursor.getColumnIndex("name")
            var found = false
            while (cursor.moveToNext()) {
                if (cursor.getString(ownerColumn) == "ownerId") found = true
            }
            assertTrue(found)
        }
    }

    @Test
    fun migrate27To28PreservesLegacyTodosWithNullDueAt() {
        val dbName = "migration-27-28"
        helper.createDatabase(dbName, 27).apply {
            execSQL(
                "INSERT INTO todos (title, isCompleted, createdAt) VALUES ('Old todo', 0, 1000)"
            )
            close()
        }

        val db = helper.runMigrationsAndValidate(
            dbName,
            28,
            true,
            JarvisDatabase.MIGRATION_27_28
        )
        db.query("SELECT title, isCompleted, dueAt FROM todos WHERE title = 'Old todo'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("Old todo", cursor.getString(0))
            assertEquals(0, cursor.getInt(1))
            assertTrue(cursor.isNull(2))
        }
    }
}
