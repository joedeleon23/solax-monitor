package com.solaxmonitor.app.data.credentials

import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.json.Json

/**
 * Credentials in a file that only the owner's password opens. Unlike the Keystore copy, it survives
 * uninstalling and works on another phone. The token is left out; signing in again gets a new one.
 * Layout: header, salt, IV, then the AES-256-GCM data.
 */
object CredentialBackup {
    const val MIN_PASSWORD_LENGTH = 12

    /** Anything larger is not a backup, so the app does not need to read it. */
    const val MAX_FILE_BYTES = 16 * 1_024

    /** Slow on purpose. Call it off the main thread. */
    fun encrypt(credentials: Credentials, password: CharArray): ByteArray {
        require(password.size >= MIN_PASSWORD_LENGTH)
        val random = SecureRandom()
        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val iv = ByteArray(IV_BYTES).also(random::nextBytes)
        val cipher = cipher(Cipher.ENCRYPT_MODE, password, salt, iv)
        return HEADER + salt + iv + cipher.doFinal(Json.encodeToString(credentials).encodeToByteArray())
    }

    /** Null if the password is wrong, or the file is damaged or not a backup. These cannot all be told apart. */
    fun decrypt(file: ByteArray, password: CharArray): Credentials? {
        val dataStart = HEADER.size + SALT_BYTES + IV_BYTES
        if (file.size !in dataStart + 1..MAX_FILE_BYTES || password.isEmpty()) return null
        if (!file.copyOf(HEADER.size).contentEquals(HEADER)) return null
        val salt = file.copyOfRange(HEADER.size, HEADER.size + SALT_BYTES)
        val iv = file.copyOfRange(HEADER.size + SALT_BYTES, dataStart)
        return try {
            val json = cipher(Cipher.DECRYPT_MODE, password, salt, iv).doFinal(file, dataStart, file.size - dataStart)
            val saved = Json.decodeFromString<Credentials>(json.decodeToString())
            // The secret will be sent to this address, so it gets the same check as a typed one.
            normalizeBaseUrl(saved.baseUrl)?.let { Credentials(it, saved.clientId, saved.clientSecret, saved.plantName) }
        } catch (_: GeneralSecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null // Also covers unreadable JSON.
        }
    }

    private fun cipher(mode: Int, password: CharArray, salt: ByteArray, iv: ByteArray): Cipher {
        val spec = PBEKeySpec(password, salt, ITERATIONS, KEY_BITS)
        val key = try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, iv))
            updateAAD(HEADER)
        }
    }

    private val HEADER = "SolaXMonitorBackup1\n".encodeToByteArray()
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128
    private const val KEY_BITS = 256
    private const val ITERATIONS = 600_000
}
