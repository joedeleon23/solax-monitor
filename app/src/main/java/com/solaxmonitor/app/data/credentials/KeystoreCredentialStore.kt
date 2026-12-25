package com.solaxmonitor.app.data.credentials

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.byteArrayPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import com.solaxmonitor.app.data.live.forgetPlant
import dagger.hilt.android.qualifiers.ApplicationContext
import java.security.KeyStore
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** Credentials and token in one AES-GCM block. The key stays in the Android Keystore. */
@Singleton
class KeystoreCredentialStore @Inject constructor(
    private val dataStore: DataStore<Preferences>,
    @param:ApplicationContext private val context: Context,
) : CredentialStore {

    @Serializable
    private class Saved(val credentials: Credentials, val token: Token? = null)

    private val blob = byteArrayPreferencesKey("credentials")
    private val installedAt = longPreferencesKey("installed_at")
    private val mutex = Mutex()

    override val hasCredentials: Flow<Boolean> = dataStore.data.map { blob in it }

    // Updates do not change the first install time. A missing value comes from a version before this check.
    override val keptFromEarlierInstall: Flow<Boolean> =
        dataStore.data.map { blob in it && (it[installedAt] ?: firstInstallTime) != firstInstallTime }

    private val firstInstallTime by lazy {
        context.packageManager.getPackageInfo(context.packageName, 0).firstInstallTime
    }

    override suspend fun useKept() {
        dataStore.edit { it[installedAt] = firstInstallTime }
    }

    override suspend fun credentials() = mutex.withLock { read()?.credentials }

    override suspend fun token() = mutex.withLock { read()?.token }

    override suspend fun save(credentials: Credentials, token: Token) =
        mutex.withLock { write(Saved(credentials, token), newAccount = true) }

    override suspend fun saveToken(token: Token) = mutex.withLock {
        read()?.let { write(Saved(it.credentials, token)) } ?: Unit
    }

    override suspend fun clear() = mutex.withLock {
        dataStore.edit {
            it.remove(blob)
            it.forgetPlant()
        }
        withContext(Dispatchers.IO) { keyStore().deleteEntry(KEY_ALIAS) }
    }

    private suspend fun read(): Saved? {
        val bytes = dataStore.data.first()[blob] ?: return null
        return try {
            val json = withContext(Dispatchers.IO) {
                val cipher = Cipher.getInstance(TRANSFORMATION)
                cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, bytes, 0, IV_BYTES))
                cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES).decodeToString()
            }
            Json.decodeFromString<Saved>(json)
        } catch (_: AEADBadTagException) {
            forgetUnreadable()
        } catch (_: SerializationException) {
            forgetUnreadable()
        }
    }

    /**
     * The key was replaced, or the block is damaged or from an incompatible version, so it can never be read again.
     * Other Keystore errors may be temporary and must not delete the credentials.
     */
    private suspend fun forgetUnreadable(): Saved? {
        dataStore.edit {
            it.remove(blob)
            it.forgetPlant()
        }
        return null
    }

    private suspend fun write(saved: Saved, newAccount: Boolean = false) {
        val json = Json.encodeToString(saved)
        val bytes = withContext(Dispatchers.IO) {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key())
            cipher.iv + cipher.doFinal(json.encodeToByteArray())
        }
        dataStore.edit {
            it[blob] = bytes
            if (newAccount) {
                it[installedAt] = firstInstallTime
                it.forgetPlant()
            }
        }
    }

    private fun keyStore() = KeyStore.getInstance(PROVIDER).apply { load(null) }

    private fun key(): SecretKey =
        keyStore().getKey(KEY_ALIAS, null) as SecretKey?
            ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER).apply {
                init(
                    KeyGenParameterSpec.Builder(
                        KEY_ALIAS,
                        KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                    )
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .setKeySize(256)
                        .build(),
                )
            }.generateKey()

    private companion object {
        const val PROVIDER = "AndroidKeyStore"
        const val KEY_ALIAS = "solax_credentials"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        const val TAG_BITS = 128
    }
}
