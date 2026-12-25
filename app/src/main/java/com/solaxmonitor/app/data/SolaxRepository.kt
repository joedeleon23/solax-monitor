package com.solaxmonitor.app.data

import com.solaxmonitor.app.data.api.ApiError
import com.solaxmonitor.app.data.api.ApiResult
import com.solaxmonitor.app.data.api.BatteryLiveDto
import com.solaxmonitor.app.data.api.DEVICES_PATH
import com.solaxmonitor.app.data.api.DEVICE_HISTORY_PATH
import com.solaxmonitor.app.data.api.DEVICE_LIVE_PATH
import com.solaxmonitor.app.data.api.ENERGY_STATS_PATH
import com.solaxmonitor.app.data.api.EnergyRowDto
import com.solaxmonitor.app.data.api.EnergyStatsRequest
import com.solaxmonitor.app.data.api.Envelope
import com.solaxmonitor.app.data.api.InverterDto
import com.solaxmonitor.app.data.api.InverterLiveDto
import com.solaxmonitor.app.data.api.PLANTS_PATH
import com.solaxmonitor.app.data.api.PLANT_TOTALS_PATH
import com.solaxmonitor.app.data.api.PageDto
import com.solaxmonitor.app.data.api.PlantDto
import com.solaxmonitor.app.data.api.PlantTotalsDto
import com.solaxmonitor.app.data.api.RESIDENTIAL
import com.solaxmonitor.app.data.api.SolaxService
import com.solaxmonitor.app.data.api.TOKEN_PATH
import com.solaxmonitor.app.data.api.errorForCode
import com.solaxmonitor.app.data.api.errorForHttpStatus
import com.solaxmonitor.app.data.audit.AuditEvent
import com.solaxmonitor.app.data.audit.AuditLog
import com.solaxmonitor.app.data.audit.AuditResult
import com.solaxmonitor.app.data.audit.toAuditResult
import com.solaxmonitor.app.data.credentials.CredentialBackup
import com.solaxmonitor.app.data.credentials.CredentialStore
import com.solaxmonitor.app.data.credentials.Credentials
import com.solaxmonitor.app.data.credentials.Token
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.ProviderException
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import retrofit2.HttpException

@Singleton
class SolaxRepository @Inject constructor(
    private val service: SolaxService,
    private val store: CredentialStore,
    private val audit: AuditLog,
    private val clock: Clock,
) {
    private val tokenMutex = Mutex()

    /** Goes up whenever the credentials are saved or removed. */
    @Volatile
    var accountVersion = 0
        private set

    val hasCredentials: Flow<Boolean> = store.hasCredentials
    val keptFromEarlierInstall: Flow<Boolean> = store.keptFromEarlierInstall

    /** Signs in and reads the plant list. Credentials are saved only if both work. */
    suspend fun connect(credentials: Credentials): ApiResult<Int> = guarded(AuditEvent.CredentialsSaved) {
        tokenMutex.withLock { signInAndSave(credentials) }
    }

    private suspend fun signInAndSave(credentials: Credentials): ApiResult<Int> {
        val token = when (val signIn = requestToken(credentials)) {
            is ApiResult.Failure -> return signIn.also { audit.record(AuditEvent.SignIn, it.error.toAuditResult()) }
            is ApiResult.Success -> signIn.value
        }
        audit.record(AuditEvent.SignIn)
        val plants = attempt { service.plants(credentials.baseUrl + PLANTS_PATH, bearer(token), RESIDENTIAL) }
        return when (plants) {
            is ApiResult.Failure -> plants.also { recordFailure(it.error) }
            is ApiResult.Success -> {
                store.save(credentials, token)
                accountVersion++
                audit.record(AuditEvent.CredentialsSaved)
                ApiResult.Success(plants.value.total ?: plants.value.records.size)
            }
        }
    }

    /**
     * Continues with credentials that were kept while the app was uninstalled. If Android deleted their key,
     * reading removes them, and the app asks for new ones.
     */
    suspend fun useKeptCredentials(): ApiResult<Unit> = guarded(AuditEvent.CredentialsSaved) {
        tokenMutex.withLock {
            if (store.credentials() == null) return ApiResult.Failure(ApiError.NotConfigured)
            store.useKept()
        }
        ApiResult.Success(Unit)
    }

    /** The content of a backup file. The caller writes it and records the result. */
    suspend fun credentialBackup(password: CharArray): ApiResult<ByteArray> =
        guarded(AuditEvent.CredentialsBackedUp) {
            val credentials = store.credentials() ?: return ApiResult.Failure(ApiError.NotConfigured)
            ApiResult.Success(withContext(Dispatchers.Default) { CredentialBackup.encrypt(credentials, password) })
        }

    /** Returns the number of plants the application can read. */
    suspend fun testConnection(): ApiResult<Int> {
        val result = plantPage()
        audit.record(AuditEvent.ConnectionTest, (result as? ApiResult.Failure)?.error.toAuditResult())
        return when (result) {
            is ApiResult.Failure -> result
            is ApiResult.Success -> ApiResult.Success(result.value.total ?: result.value.records.size)
        }
    }

    suspend fun removeCredentials(): ApiResult<Unit> = guarded(AuditEvent.CredentialsRemoved) {
        tokenMutex.withLock {
            store.clear()
            accountVersion++
        }
        audit.record(AuditEvent.CredentialsRemoved)
        ApiResult.Success(Unit)
    }

    /** Runs [block] only if the credentials are still those of [version]. They cannot change while it runs. */
    suspend fun ifSameAccount(version: Int, block: suspend () -> Unit): Boolean = tokenMutex.withLock {
        (version == accountVersion).also { if (it) block() }
    }

    suspend fun plants(): ApiResult<List<PlantDto>> =
        allPages { plantPage(it) }

    suspend fun plant(plantId: String): ApiResult<PlantDto?> = when (val page = plantPage(plantId = plantId)) {
        is ApiResult.Failure -> page
        is ApiResult.Success -> ApiResult.Success(page.value.records.find { it.plantId == plantId })
    }

    private suspend fun plantPage(page: Int? = null, plantId: String? = null): ApiResult<PageDto<PlantDto>> =
        call { base, auth -> service.plants(base + PLANTS_PATH, auth, RESIDENTIAL, page, plantId) }

    /** The plant with the name the owner typed, or the only plant if they typed none. Null means they have to pick. */
    suspend fun plantToOpen(): ApiResult<PlantDto?> = guarded(AuditEvent.ApiError) {
        val name = store.credentials()?.plantName.orEmpty().trim()
        if (name.isEmpty()) {
            // The first page already shows whether there is only one.
            return when (val first = plantPage()) {
                is ApiResult.Failure -> first
                is ApiResult.Success ->
                    ApiResult.Success(first.value.records.singleOrNull()?.takeIf { (first.value.pages ?: 1) <= 1 })
            }
        }
        when (val all = plants()) {
            is ApiResult.Failure -> all
            is ApiResult.Success ->
                ApiResult.Success(all.value.singleOrNull { it.plantName?.trim().equals(name, ignoreCase = true) })
        }
    }

    suspend fun plantTotals(plantId: String): ApiResult<PlantTotalsDto> =
        call { base, auth -> service.plantTotals(base + PLANT_TOTALS_PATH, auth, plantId, RESIDENTIAL) }

    suspend fun inverters(plantId: String): ApiResult<List<InverterDto>> =
        allPages { page ->
            call { base, auth -> service.inverters(base + DEVICES_PATH, auth, plantId, RESIDENTIAL, page = page) }
        }

    // shortcut: at most 50 pages (500 plants), search by name on the server if an account ever has more.
    private suspend fun <T> allPages(request: suspend (Int?) -> ApiResult<PageDto<T>>): ApiResult<List<T>> {
        val records = mutableListOf<T>()
        for (page in 1..MAX_PAGES) {
            when (val reply = request(page.takeIf { it > 1 })) {
                is ApiResult.Failure -> return reply
                is ApiResult.Success -> {
                    records += reply.value.records
                    if (reply.value.records.isEmpty() || page >= (reply.value.pages ?: 1)) break
                }
            }
        }
        return ApiResult.Success(records)
    }

    suspend fun inverterLive(inverterSn: String): ApiResult<List<InverterLiveDto>> =
        call { base, auth -> service.inverterLive(base + DEVICE_LIVE_PATH, auth, inverterSn, RESIDENTIAL) }

    suspend fun batteriesLive(inverterSn: String): ApiResult<List<BatteryLiveDto>> =
        call { base, auth -> service.batteriesLive(base + DEVICE_LIVE_PATH, auth, inverterSn, RESIDENTIAL) }

    suspend fun inverterHistory(inverterSn: String, times: LongRange, minutes: Int): ApiResult<List<InverterLiveDto>> =
        call { base, auth ->
            service.inverterHistory(
                base + DEVICE_HISTORY_PATH, auth, inverterSn, times.first, times.last, minutes, RESIDENTIAL,
            )
        }

    suspend fun batteryHistory(inverterSn: String, times: LongRange, minutes: Int): ApiResult<List<BatteryLiveDto>> =
        call { base, auth ->
            service.batteryHistory(
                base + DEVICE_HISTORY_PATH, auth, inverterSn, times.first, times.last, minutes, RESIDENTIAL,
            )
        }

    suspend fun energyStats(plantId: String, dateType: Int, date: String): ApiResult<List<EnergyRowDto>> {
        val request = EnergyStatsRequest(plantId, dateType, date, RESIDENTIAL)
        return when (val stats = call { base, auth -> service.energyStats(base + ENERGY_STATS_PATH, auth, request) }) {
            is ApiResult.Failure -> stats
            is ApiResult.Success -> ApiResult.Success(stats.value.rows)
        }
    }

    /** Every data call goes through here: one shared token, and one retry if SolaX rejects it. */
    private suspend fun <T : Any> call(request: suspend (String, String) -> Envelope<T>): ApiResult<T> =
        guarded(AuditEvent.ApiError) {
            val first = when (val session = session(rejected = null)) {
                is ApiResult.Failure -> return session
                is ApiResult.Success -> session.value
            }
            var result = attempt { request(first.credentials.baseUrl, bearer(first.token)) }
            if ((result as? ApiResult.Failure)?.error == ApiError.Authentication) {
                result = when (val second = session(rejected = first.token.value)) {
                    is ApiResult.Failure -> return second
                    is ApiResult.Success ->
                        attempt { request(second.value.credentials.baseUrl, bearer(second.value.token)) }
                }
            }
            (result as? ApiResult.Failure)?.let { recordFailure(it.error) }
            result
        }

    private class Session(val credentials: Credentials, val token: Token)

    /**
     * Credentials and token are read under one lock, so they always belong together.
     * Parallel callers wait here and share one refresh.
     */
    private suspend fun session(rejected: String?): ApiResult<Session> = tokenMutex.withLock {
        // Also covers the widgets, which can run before the app has asked the owner.
        if (store.keptFromEarlierInstall.first()) return ApiResult.Failure(ApiError.NotConfigured)
        val credentials = store.credentials() ?: return ApiResult.Failure(ApiError.NotConfigured)
        val saved = store.token()?.takeIf { it.value != rejected && it.expiresAtMillis > clock.millis() }
        if (saved != null && saved.expiresAtMillis - clock.millis() > RENEW_BEFORE_MILLIS) {
            return ApiResult.Success(Session(credentials, saved))
        }
        val fresh = requestToken(credentials)
        audit.record(AuditEvent.TokenRefresh, (fresh as? ApiResult.Failure)?.error.toAuditResult())
        when (fresh) {
            is ApiResult.Success -> {
                store.saveToken(fresh.value)
                ApiResult.Success(Session(credentials, fresh.value))
            }
            // An early renewal that fails must not block a token that still works.
            is ApiResult.Failure -> if (saved != null) ApiResult.Success(Session(credentials, saved)) else fresh
        }
    }

    /** Phone storage or Keystore trouble becomes an ordinary error instead of a crash. */
    private suspend inline fun <T> guarded(event: AuditEvent, block: () -> ApiResult<T>): ApiResult<T> {
        try {
            return block()
        } catch (_: IOException) {
        } catch (_: GeneralSecurityException) {
        } catch (_: ProviderException) {
        }
        audit.record(event, AuditResult.Unexpected)
        return ApiResult.Failure(ApiError.Unexpected)
    }

    private suspend fun requestToken(credentials: Credentials): ApiResult<Token> {
        val response = attempt(::tokenError) {
            service.token(credentials.baseUrl + TOKEN_PATH, credentials.clientId, credentials.clientSecret)
        }
        return when (response) {
            is ApiResult.Failure -> response
            is ApiResult.Success -> ApiResult.Success(
                Token(response.value.accessToken, clock.millis() + response.value.expiresInSeconds * 1_000),
            )
        }
    }

    /** Exceptions are reduced to a fixed error here, so their messages never reach the log or the screen. */
    private suspend fun <T : Any> attempt(
        errorFor: (Int) -> ApiError? = ::errorForCode,
        request: suspend () -> Envelope<T>,
    ): ApiResult<T> = try {
        val response = request()
        val error = errorFor(response.code)
        val value = response.result
        when {
            error != null -> ApiResult.Failure(error)
            value == null -> ApiResult.Failure(ApiError.Unexpected)
            else -> ApiResult.Success(value)
        }
    } catch (e: HttpException) {
        ApiResult.Failure(errorForHttpStatus(e.code()))
    } catch (_: IOException) {
        ApiResult.Failure(ApiError.Offline)
    } catch (e: CancellationException) {
        throw e
    } catch (_: RuntimeException) {
        // Malformed JSON, an empty reply, or a token that cannot be sent in a header.
        ApiResult.Failure(ApiError.Unexpected)
    }

    private suspend fun recordFailure(error: ApiError) {
        val event = if (error == ApiError.RateLimited) AuditEvent.RateLimit else AuditEvent.ApiError
        audit.record(event, error.toAuditResult())
    }

    // The documentation requires a lowercase "bearer".
    private fun bearer(token: Token) = "bearer ${token.value}"

    private companion object {
        const val MAX_PAGES = 50
        const val RENEW_BEFORE_MILLIS = 60 * 60 * 1_000L
    }
}

/** The token call reports success as 0, unlike every other call. */
private fun tokenError(code: Int): ApiError? = if (code == 0) null else errorForCode(code) ?: ApiError.Unexpected
