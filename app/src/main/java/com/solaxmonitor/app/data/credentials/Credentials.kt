package com.solaxmonitor.app.data.credentials

import java.net.URI
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

/** Not data classes, so secrets can never appear through toString(). */
@Serializable
class Credentials(
    val baseUrl: String,
    val clientId: String,
    val clientSecret: String,
    /** Optional. Says which plant to open when the account has several. Missing in data saved before 2.2. */
    val plantName: String = "",
)

@Serializable
class Token(val value: String, val expiresAtMillis: Long)

interface CredentialStore {
    val hasCredentials: Flow<Boolean>

    /** True if the credentials were kept when the app was uninstalled, and the owner has not said yet to use them. */
    val keptFromEarlierInstall: Flow<Boolean>
    suspend fun useKept()
    suspend fun credentials(): Credentials?
    suspend fun token(): Token?
    suspend fun save(credentials: Credentials, token: Token)
    suspend fun saveToken(token: Token)
    suspend fun clear()
}

/**
 * Returns "https://host" for a SolaX address, or null. The Client Secret is sent to this host,
 * so anything other than HTTPS on solaxcloud.com is refused.
 */
fun normalizeBaseUrl(input: String): String? {
    val text = input.trim()
    val uri = runCatching { URI(if ("://" in text) text else "https://$text") }.getOrNull() ?: return null
    val host = uri.host?.lowercase() ?: return null
    val trusted = host == "solaxcloud.com" || host.endsWith(".solaxcloud.com")
    val plain = uri.userInfo == null && (uri.port == -1 || uri.port == 443)
    return if (uri.scheme.equals("https", ignoreCase = true) && trusted && plain) "https://$host" else null
}
