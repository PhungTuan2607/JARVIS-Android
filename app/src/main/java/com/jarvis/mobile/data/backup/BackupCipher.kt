package com.jarvis.mobile.data.backup

import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

object BackupCipher {

    private const val MAGIC = "JARVIS_BACKUP_V1"
    private const val SALT_SIZE = 16
    private const val IV_SIZE = 12
    private const val KEY_LENGTH = 256
    private const val ITERATION_COUNT = 210000
    private const val LEGACY_ITERATION_COUNT = 65536

    fun encrypt(plainText: String, password: String): ByteArray {
        val random = SecureRandom()
        val salt = ByteArray(SALT_SIZE)
        random.nextBytes(salt)

        val iv = ByteArray(IV_SIZE)
        random.nextBytes(iv)

        val secretKey = deriveKey(password, salt, ITERATION_COUNT)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey, GCMParameterSpec(128, iv))

        val cipherText = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        val magicBytes = MAGIC.toByteArray(Charsets.UTF_8)

        val buffer = ByteBuffer.allocate(magicBytes.size + SALT_SIZE + IV_SIZE + cipherText.size)
        buffer.put(magicBytes)
        buffer.put(salt)
        buffer.put(iv)
        buffer.put(cipherText)

        return buffer.array()
    }

    fun decrypt(encryptedBytes: ByteArray, password: String): String {
        val magicBytes = MAGIC.toByteArray(Charsets.UTF_8)
        if (encryptedBytes.size < magicBytes.size + SALT_SIZE + IV_SIZE) {
            throw IllegalArgumentException("Invalid backup payload size")
        }

        val buffer = ByteBuffer.wrap(encryptedBytes)
        val header = ByteArray(magicBytes.size)
        buffer.get(header)

        if (!header.contentEquals(magicBytes)) {
            throw IllegalArgumentException("Invalid magic header")
        }

        val salt = ByteArray(SALT_SIZE)
        buffer.get(salt)

        val iv = ByteArray(IV_SIZE)
        buffer.get(iv)

        val cipherText = ByteArray(buffer.remaining())
        buffer.get(cipherText)

        return try {
            val secretKey = deriveKey(password, salt, ITERATION_COUNT)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(128, iv))
            String(cipher.doFinal(cipherText), Charsets.UTF_8)
        } catch (e: Exception) {
            val secretKeyLegacy = deriveKey(password, salt, LEGACY_ITERATION_COUNT)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, secretKeyLegacy, GCMParameterSpec(128, iv))
            String(cipher.doFinal(cipherText), Charsets.UTF_8)
        }
    }

    private fun deriveKey(password: String, salt: ByteArray, iterations: Int = ITERATION_COUNT): SecretKey {
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val spec = PBEKeySpec(password.toCharArray(), salt, iterations, KEY_LENGTH)
        val keyBytes = factory.generateSecret(spec).encoded
        return SecretKeySpec(keyBytes, "AES")
    }
}
