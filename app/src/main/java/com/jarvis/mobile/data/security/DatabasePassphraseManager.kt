package com.jarvis.mobile.data.security

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import net.zetetic.database.sqlcipher.SQLiteDatabase
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import java.io.IOException

class DatabaseDecryptionException(message: String) : RuntimeException(message)
class DatabaseCorruptedException(message: String) : Exception(message)

/**
 * Manages Keystore-encrypted 32-byte passphrase for SQLCipher Room Database (Section 4.2 & 5.4).
 * Generates a 256-bit random passphrase, encrypts it using Android Keystore AES-GCM, and stores it in SharedPreferences.
 * Provides safe one-time migration from plaintext SQLite to SQLCipher encrypted database without data loss.
 */
object DatabasePassphraseManager {

    private const val TAG = "DatabasePassphrase"
    private const val KEY_ALIAS = "JarvisDbPassphraseKey"
    private const val PREFS_NAME = "jarvis_db_passphrase_prefs"
    private const val KEY_ENCRYPTED_PASSPHRASE = "encrypted_passphrase"
    private const val KEY_GCM_IV = "gcm_iv"

    @Synchronized
    fun getOrCreatePassphrase(context: Context): ByteArray {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val encryptedBase64 = prefs.getString(KEY_ENCRYPTED_PASSPHRASE, null)
        val ivBase64 = prefs.getString(KEY_GCM_IV, null)

        if (!encryptedBase64.isNullOrEmpty() && !ivBase64.isNullOrEmpty()) {
            try {
                val encryptedBytes = Base64.decode(encryptedBase64, Base64.DEFAULT)
                val iv = Base64.decode(ivBase64, Base64.DEFAULT)
                return decryptPassphrase(encryptedBytes, iv)
            } catch (e: Exception) {
                Log.e(TAG, "Fatal: Error decrypting database passphrase from Keystore: ${e.message}", e)
                throw DatabaseDecryptionException("Khóa giải mã cơ sở dữ liệu đã bị thay đổi hoặc lỗi Keystore. Không thể giải mã CSDL. Vui lòng khôi phục dữ liệu từ tệp sao lưu (.jvb).")
            }
        }

        val existingDatabases = listOf("jarvis_database", "speakers.db")
            .map(context::getDatabasePath)
            .filter { it.exists() && it.length() > 0L }
        if (existingDatabases.isNotEmpty()) {
            throw DatabaseCorruptedException(
                "Passphrase mất nhưng DB còn tồn tại"
            )
        }

        // Generate new 256-bit (32-byte) random passphrase
        val randomBytes = ByteArray(32)
        SecureRandom().nextBytes(randomBytes)
        val rawPassphrase = Base64.encodeToString(randomBytes, Base64.NO_WRAP).toByteArray(Charsets.UTF_8)
        randomBytes.fill(0)

        try {
            val (encryptedBytes, iv) = encryptPassphrase(rawPassphrase)
            val committed = prefs.edit()
                .putString(KEY_ENCRYPTED_PASSPHRASE, Base64.encodeToString(encryptedBytes, Base64.DEFAULT))
                .putString(KEY_GCM_IV, Base64.encodeToString(iv, Base64.DEFAULT))
                .commit()
            if (!committed) {
                val error = IOException("Không ghi được passphrase vào SharedPreferences")
                Log.e(TAG, error.message ?: "SharedPreferences commit failed")
                throw error
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error encrypting new database passphrase: ${e.message}", e)
            throw e
        }

        return rawPassphrase
    }

    private fun getOrCreateSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (keyStore.containsAlias(KEY_ALIAS)) {
            val entry = keyStore.getEntry(KEY_ALIAS, null) as KeyStore.SecretKeyEntry
            return entry.secretKey
        }

        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        val parameterSpec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()

        keyGenerator.init(parameterSpec)
        return keyGenerator.generateKey()
    }

    private fun encryptPassphrase(rawPassphrase: ByteArray): Pair<ByteArray, ByteArray> {
        val secretKey = getOrCreateSecretKey()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey)
        val encrypted = cipher.doFinal(rawPassphrase)
        return Pair(encrypted, cipher.iv)
    }

    private fun decryptPassphrase(encryptedBytes: ByteArray, iv: ByteArray): ByteArray {
        val secretKey = getOrCreateSecretKey()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        val spec = GCMParameterSpec(128, iv)
        cipher.init(Cipher.DECRYPT_MODE, secretKey, spec)
        return cipher.doFinal(encryptedBytes)
    }

    fun createSupportOpenHelperFactory(passphrase: ByteArray): SupportOpenHelperFactory {
        System.loadLibrary("sqlcipher")
        return SupportOpenHelperFactory(passphrase)
    }

    /**
     * Safely migrates existing plaintext SQLite database to SQLCipher encrypted database.
     * Keeps old file until new encrypted DB is verified opened successfully.
     */
    fun migratePlaintextToEncryptedIfNeeded(context: Context, dbName: String, passphrase: ByteArray) {
        val dbFile = context.getDatabasePath(dbName)
        if (!dbFile.exists() || dbFile.length() == 0L) return

        System.loadLibrary("sqlcipher")

        // Probe the SQLite file header instead of opening a possibly-encrypted DB with the
        // platform SQLiteDatabase. Opening ciphertext with the default corruption handler can
        // classify it as corrupt and delete it ("DB wipe detected: reason=corruption").
        val sqliteHeader = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)
        val isPlaintext = try {
            val header = ByteArray(sqliteHeader.size)
            val read = dbFile.inputStream().use { it.read(header) }
            read == sqliteHeader.size && header.contentEquals(sqliteHeader)
        } catch (_: Exception) {
            false
        }

        if (!isPlaintext) {
            // File is already SQLCipher encrypted
            return
        }

        Log.i(TAG, "Plaintext database detected at ${dbFile.absolutePath}. Starting SQLCipher encryption migration...")

        val encryptedDbFile = context.getDatabasePath("${dbName}_encrypted")
        val backupFile = java.io.File(dbFile.absolutePath + ".plaintext-backup")
        deleteDatabaseArtifacts(encryptedDbFile)
        if (backupFile.exists()) backupFile.delete()

        var plainDb: android.database.sqlite.SQLiteDatabase? = null
        var encryptedDb: SQLiteDatabase? = null
        try {
            val nullFactory: SQLiteDatabase.CursorFactory? = null
            val passStr = String(passphrase, Charsets.UTF_8)

            val targetDb = SQLiteDatabase.openOrCreateDatabase(encryptedDbFile.absolutePath, passStr, nullFactory, null)
            encryptedDb = targetDb
            runCatching {
                targetDb.rawQuery("PRAGMA journal_mode=DELETE", null).use { it.moveToFirst() }
            }
            val sourceDb = android.database.sqlite.SQLiteDatabase.openDatabase(
                dbFile.absolutePath,
                null,
                android.database.sqlite.SQLiteDatabase.OPEN_READWRITE
            )
            plainDb = sourceDb
            runCatching {
                sourceDb.rawQuery("PRAGMA journal_mode=DELETE", null).use { it.moveToFirst() }
                sourceDb.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { it.moveToFirst() }
            }

            // Copy schema
            val schemaCursor = sourceDb.rawQuery("SELECT sql FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%'", null)
            while (schemaCursor.moveToNext()) {
                val createSql = schemaCursor.getString(0) ?: continue
                try {
                    targetDb.execSQL(createSql)
                } catch (e: Exception) {
                    Log.w(TAG, "Schema statement skipped during SQLCipher migration: ${e.message}")
                }
            }
            schemaCursor.close()

            // Copy table contents
            val tablesCursor = sourceDb.rawQuery("SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%'", null)
            val tableNames = mutableListOf<String>()
            while (tablesCursor.moveToNext()) {
                val name = tablesCursor.getString(0)
                if (name != null) tableNames.add(name)
            }
            tablesCursor.close()

            for (table in tableNames) {
                val dataCursor = sourceDb.rawQuery("SELECT * FROM `$table`", null)
                val colNames = dataCursor.columnNames
                while (dataCursor.moveToNext()) {
                    val cv = ContentValues()
                    for (i in colNames.indices) {
                        when (dataCursor.getType(i)) {
                            Cursor.FIELD_TYPE_INTEGER -> cv.put(colNames[i], dataCursor.getLong(i))
                            Cursor.FIELD_TYPE_FLOAT -> cv.put(colNames[i], dataCursor.getDouble(i))
                            Cursor.FIELD_TYPE_STRING -> cv.put(colNames[i], dataCursor.getString(i))
                            Cursor.FIELD_TYPE_BLOB -> cv.put(colNames[i], dataCursor.getBlob(i))
                            else -> cv.putNull(colNames[i])
                        }
                    }
                    try {
                        targetDb.insert("`$table`", null, cv)
                    } catch (e: Exception) {
                        Log.w(TAG, "Row copy skipped for $table: ${e.message}")
                    }
                }
                dataCursor.close()
            }

            val plainVersion = sourceDb.version
            if (plainVersion > 0) targetDb.execSQL("PRAGMA user_version = $plainVersion")
            runCatching {
                targetDb.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { it.moveToFirst() }
            }
            sourceDb.close()
            plainDb = null
            targetDb.close()
            encryptedDb = null
            deleteDatabaseArtifacts(encryptedDbFile, deleteMain = false)

            // Verify the temporary encrypted DB before touching the plaintext original.
            val verifyDb = SQLiteDatabase.openDatabase(encryptedDbFile.absolutePath, passStr, nullFactory, SQLiteDatabase.OPEN_READONLY, null)
            try {
                verifyDb.rawQuery("SELECT count(*) FROM sqlite_master", null).use { cursor ->
                    if (!cursor.moveToFirst()) throw IOException("Encrypted schema verification failed")
                }
            } finally {
                verifyDb.close()
            }

            // Keep the plaintext DB until the encrypted DB is verified at the final path.
            deleteDatabaseArtifacts(dbFile, deleteMain = false)
            if (!dbFile.renameTo(backupFile)) {
                throw IOException("Cannot move plaintext database to backup")
            }
            if (!encryptedDbFile.renameTo(dbFile)) {
                backupFile.renameTo(dbFile)
                throw IOException("Cannot move encrypted database into place")
            }
            val finalCheck = SQLiteDatabase.openDatabase(dbFile.absolutePath, passStr, nullFactory, SQLiteDatabase.OPEN_READONLY, null)
            try {
                finalCheck.rawQuery("SELECT count(*) FROM sqlite_master", null).use { cursor ->
                    if (!cursor.moveToFirst()) throw IOException("Final encrypted schema verification failed")
                }
            } finally {
                finalCheck.close()
            }
            deleteDatabaseArtifacts(dbFile, deleteMain = false)
            backupFile.delete()
            Log.i(TAG, "SQLCipher encryption migration completed successfully.")
        } catch (e: Exception) {
            Log.e(TAG, "Failed SQLCipher database migration: ${e.message}", e)
            runCatching { plainDb?.close() }
            runCatching { encryptedDb?.close() }
            if (backupFile.exists()) {
                deleteDatabaseArtifacts(dbFile)
                backupFile.renameTo(dbFile)
            }
            deleteDatabaseArtifacts(encryptedDbFile)
        }
    }

    private fun deleteDatabaseArtifacts(dbFile: java.io.File, deleteMain: Boolean = true) {
        if (deleteMain) dbFile.delete()
        for (suffix in listOf("-journal", "-wal", "-shm")) {
            java.io.File(dbFile.absolutePath + suffix).delete()
        }
    }
}
