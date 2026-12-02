package com.jarvis.mobile.data.local

import android.database.sqlite.SQLiteDatabase
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.jarvis.mobile.data.security.DatabasePassphraseManager
import org.junit.Assert.assertEquals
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
        JarvisDatabase::class.java.canonicalName,
        FrameworkSQLiteOpenHelperFactory()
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

        // Verify that database is now encrypted with SQLCipher and cannot be opened as plaintext
        var failedPlainOpen = false
        try {
            val plainAttempt = SQLiteDatabase.openDatabase(dbFile.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
            plainAttempt.execSQL("SELECT * FROM sample")
            plainAttempt.close()
        } catch (_: Exception) {
            failedPlainOpen = true
        }
        assertTrue("SQLCipher database should fail to open as plaintext", failedPlainOpen)

        // Verify SQLCipher can open with passphrase
        net.sqlcipher.database.SQLiteDatabase.loadLibs(context)
        val passStr = String(passphrase, Charsets.UTF_8)
        val nullFactory: net.sqlcipher.database.SQLiteDatabase.CursorFactory? = null
        val encryptedDb = net.sqlcipher.database.SQLiteDatabase.openDatabase(dbFile.absolutePath, passStr, nullFactory, net.sqlcipher.database.SQLiteDatabase.OPEN_READONLY)
        val cursor = encryptedDb.rawQuery("SELECT name FROM sample WHERE id = 1", null)
        assertTrue(cursor.moveToFirst())
        assertEquals("JARVIS", cursor.getString(0))
        cursor.close()
        encryptedDb.close()
        dbFile.delete()
    }
}
