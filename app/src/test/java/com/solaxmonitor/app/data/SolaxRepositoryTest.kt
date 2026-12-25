package com.solaxmonitor.app.data

import com.solaxmonitor.app.data.api.ApiError
import com.solaxmonitor.app.data.api.ApiResult
import com.solaxmonitor.app.data.api.PLANTS_PATH
import com.solaxmonitor.app.data.api.TOKEN_PATH
import com.solaxmonitor.app.data.audit.AuditEvent
import com.solaxmonitor.app.data.audit.AuditLog
import com.solaxmonitor.app.data.audit.AuditResult
import com.solaxmonitor.app.data.credentials.Credentials
import com.solaxmonitor.app.data.credentials.Token
import java.time.Clock
import java.time.Duration
import java.time.ZoneOffset
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.SocketEffect
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** The real repository, Retrofit service and audit log, against a local server. */
class SolaxRepositoryTest {
    private val solax = FakeSolax()
    private val store = FakeCredentialStore()
    private val clock = Clock.fixed(NOW, ZoneOffset.UTC)
    private val audit = AuditLog(FakeAuditDao(), clock)
    private val repository = SolaxRepository(createSolaxService(), store, audit, clock)
    private val credentials = Credentials(solax.baseUrl, FAKE_CLIENT_ID, FAKE_SECRET)

    @After
    fun closeServer() = solax.close()

    // Credentials kept from an earlier install

    @Test
    fun `kept credentials send nothing until the owner chooses to use them`() = test {
        repository.connect(credentials)
        val signIns = solax.tokenCalls.size
        val calls = solax.plantCalls.size
        store.keptFromEarlierInstall.value = true

        assertFailure(ApiError.NotConfigured, repository.testConnection())
        assertEquals(signIns, solax.tokenCalls.size)
        assertEquals(calls, solax.plantCalls.size)

        store.useKept()
        assertEquals(ApiResult.Success(1), repository.testConnection())
    }

    @Test
    fun `the connection test counts every plant with one request`() = test {
        repository.connect(credentials)
        solax.onPlants = { plantsReply(listOf("1", "2"), pages = 3) }
        val before = solax.plantCalls.size
        assertEquals(ApiResult.Success(6), repository.testConnection())
        assertEquals(before + 1, solax.plantCalls.size)
        assertEquals(ApiResult.Success(6), repository.plants().let { ApiResult.Success((it as ApiResult.Success).value.size) })
        assertEquals(before + 4, solax.plantCalls.size)
    }

    // Sign-in

    @Test
    fun `sign-in posts exactly the documented form fields`() = test {
        val awkward = "FAKE+secret&grant_type=x%20"
        repository.connect(Credentials(solax.baseUrl, FAKE_CLIENT_ID, awkward))

        val request = solax.tokenCalls.single()
        val form = "http://form.invalid/?${request.body?.utf8()}".toHttpUrl()
        assertEquals("POST", request.method)
        assertEquals("Nothing may go in the URL", TOKEN_PATH, request.target)
        assertEquals(setOf("client_id", "client_secret", "grant_type"), form.queryParameterNames)
        assertEquals(FAKE_CLIENT_ID, form.queryParameter("client_id"))
        assertEquals(awkward, form.queryParameter("client_secret"))
        assertEquals("client_credentials", form.queryParameter("grant_type"))
    }

    @Test
    fun `sign-in saves only after the plant call, and sends a lowercase bearer`() = test {
        val savedTooEarly = AtomicBoolean()
        solax.onPlants = {
            savedTooEarly.set(runBlocking { store.credentials() } != null)
            plantsReply()
        }

        assertEquals(ApiResult.Success(1), repository.connect(credentials))

        assertFalse(savedTooEarly.get())
        assertSame(credentials, store.credentials())
        assertEquals(FAKE_TOKEN, store.token()?.value)
        assertEquals(NOW.toEpochMilli() + THIRTY_DAYS_SECONDS * 1_000, store.token()?.expiresAtMillis)
        // The reply says token_type "Bearer". The header must not copy it.
        assertEquals(listOf("bearer $FAKE_TOKEN"), authorizations())
        assertEquals("$PLANTS_PATH?businessType=1", solax.plantCalls.single().target)
    }

    @Test
    fun `rejected credentials are an authentication error and nothing is saved`() = test {
        solax.onToken = { failure(10400) }

        assertFailure(ApiError.Authentication, repository.connect(credentials))

        assertNull(store.credentials())
        assertNull(store.token())
        assertTrue(solax.plantCalls.isEmpty())
        assertEquals(AuditEvent.SignIn to AuditResult.Authentication, lastAudit())
    }

    @Test
    fun `the data success code is not success for the token call`() = test {
        solax.onToken = { http(200, tokenJson().replace("\"code\":0", "\"code\":10000")) }

        assertFailure(ApiError.Unexpected, repository.connect(credentials))
        assertNull(store.credentials())
    }

    @Test
    fun `a failed plant call saves nothing and keeps the earlier credentials`() = test {
        solax.onPlants = { failure(10403) }
        assertFailure(ApiError.Permission, repository.connect(credentials))
        assertNull(store.credentials())

        signedIn(FAKE_TOKEN)
        assertFailure(ApiError.Permission, repository.connect(Credentials(solax.baseUrl, "FAKE-OTHER", "FAKE-OTHER")))
        assertSame(credentials, store.credentials())
    }

    // Tokens

    @Test
    fun `a valid saved token is reused`() = test {
        signedIn("FAKE-SAVED")

        repeat(2) { assertTrue(repository.plants() is ApiResult.Success) }

        assertTrue(solax.tokenCalls.isEmpty())
        assertEquals(listOf("bearer FAKE-SAVED", "bearer FAKE-SAVED"), authorizations())
    }

    @Test
    fun `an expired or nearly expired token is renewed first`() = test {
        for (left in listOf(Duration.ofHours(-1), Duration.ofHours(1))) {
            solax.tokenCalls.clear()
            solax.plantCalls.clear()
            signedIn("FAKE-OLD", left)

            assertTrue(repository.plants() is ApiResult.Success)

            assertEquals("Time left: $left", 1, solax.tokenCalls.size)
            assertEquals(listOf("bearer $FAKE_TOKEN"), authorizations())
            assertEquals(FAKE_TOKEN, store.token()?.value)
        }
    }

    @Test
    fun `a rejected token is renewed once and the call repeated once`() = test {
        for (rejection in listOf(failure(10402), http(401))) {
            solax.tokenCalls.clear()
            solax.plantCalls.clear()
            signedIn("FAKE-OLD")
            solax.onPlants = { if (it.headers["Authorization"] == "bearer FAKE-OLD") rejection else plantsReply() }

            assertTrue(repository.plants() is ApiResult.Success)

            assertEquals(1, solax.tokenCalls.size)
            assertEquals(listOf("bearer FAKE-OLD", "bearer $FAKE_TOKEN"), authorizations())
            assertEquals(FAKE_TOKEN, store.token()?.value)
        }
    }

    @Test
    fun `a second rejection stops`() = test {
        signedIn("FAKE-OLD")
        solax.onPlants = { failure(10402) }

        assertFailure(ApiError.Authentication, repository.plants())

        assertEquals(1, solax.tokenCalls.size)
        assertEquals(2, solax.plantCalls.size)
        assertEquals(AuditEvent.ApiError to AuditResult.Authentication, lastAudit())
    }

    @Test
    fun `a refused renewal stops without repeating the call`() = test {
        signedIn("FAKE-OLD")
        solax.onPlants = { failure(10402) }
        solax.onToken = { failure(10406) }

        assertFailure(ApiError.RateLimited, repository.plants())

        assertEquals(1, solax.tokenCalls.size)
        assertEquals(1, solax.plantCalls.size)
        assertEquals(AuditEvent.TokenRefresh to AuditResult.RateLimited, lastAudit())
    }

    // The slow token reply keeps the first request open while the others arrive. Without the mutex, each asks too.

    @Test
    fun `parallel calls with an expired token share one renewal`() = test {
        signedIn("FAKE-OLD", Duration.ofHours(-1))
        solax.onToken = { slowTokenReply() }

        assertTrue(parallelPlants().all { it is ApiResult.Success })
        assertEquals(1, solax.tokenCalls.size)
    }

    @Test
    fun `parallel calls with a rejected token share one renewal`() = test {
        signedIn("FAKE-OLD")
        solax.onToken = { slowTokenReply() }
        solax.onPlants = { if (it.headers["Authorization"] == "bearer FAKE-OLD") failure(10402) else plantsReply() }

        assertTrue(parallelPlants().all { it is ApiResult.Success })
        assertEquals(1, solax.tokenCalls.size)
    }

    // Errors

    @Test
    fun `response codes become fixed errors without a retry`() = test {
        val cases = mapOf(
            10403 to ApiError.Permission,
            10405 to ApiError.RateLimited,
            10406 to ApiError.RateLimited,
            11500 to ApiError.Server,
            98765 to ApiError.Unexpected,
        )
        for ((code, error) in cases) assertPlantsFail("Code $code", error) { failure(code) }
    }

    @Test
    fun `HTTP errors become fixed errors without a retry`() = test {
        val cases = mapOf(403 to ApiError.Permission, 429 to ApiError.RateLimited, 500 to ApiError.Server, 404 to ApiError.Unexpected)
        for ((status, error) in cases) assertPlantsFail("HTTP $status", error) { http(status, FAKE_SECRET) }
    }

    @Test
    fun `HTTP errors on the token call become fixed errors`() = test {
        val cases = mapOf(401 to ApiError.Authentication, 429 to ApiError.RateLimited, 500 to ApiError.Server)
        for ((status, error) in cases) {
            solax.onToken = { http(status, FAKE_SECRET) }
            assertFailure(error, repository.connect(credentials))
        }
        assertNull(store.credentials())
    }

    @Test
    fun `malformed and incomplete data replies are unexpected errors`() = test {
        val bodies = listOf(
            "",
            "<html>busy</html>",
            """{"code":10000,"result":{"records":[""",
            """{"result":{"records":[]}}""",
            """{"code":10000,"result":null}""",
            """{"code":10000,"result":{"records":[{"plantName":"$FAKE_PLANT"}]}}""",
        )
        for (body in bodies) assertPlantsFail("Body $body", ApiError.Unexpected) { http(200, body) }
    }

    @Test
    fun `malformed and incomplete token replies are unexpected errors`() = test {
        val bodies = listOf(
            "not json",
            """{"code":0}""",
            """{"code":0,"result":{"expires_in":100}}""",
            """{"code":0,"result":{"access_token":"$FAKE_TOKEN"}}""",
        )
        for (body in bodies) {
            solax.onToken = { http(200, body) }
            assertFailure(ApiError.Unexpected, repository.connect(credentials))
        }
        assertNull(store.credentials())
    }

    @Test
    fun `a reply without a body is an error, not a crash`() = test {
        signedIn(FAKE_TOKEN)
        solax.onPlants = { MockResponse.Builder().code(204).build() }

        assertFailure(ApiError.Unexpected, repository.plants())
    }

    @Test
    fun `a token that cannot be sent in a header is an error, not a crash`() = test {
        solax.onToken = { http(200, tokenJson("""FAKE\nTOKEN""")) }

        assertFailure(ApiError.Unexpected, repository.connect(credentials))
        assertNull(store.credentials())
    }

    @Test
    fun `a dropped connection and an unreachable server are offline`() = test {
        assertPlantsFail("Dropped", ApiError.Offline) {
            MockResponse.Builder().onResponseStart(SocketEffect.CloseSocket()).build()
        }
        val gone = FakeSolax().apply { close() }.baseUrl
        assertFailure(ApiError.Offline, repository.connect(Credentials(gone, FAKE_CLIENT_ID, FAKE_SECRET)))
    }

    @Test
    fun `without credentials nothing is sent`() = test {
        assertFailure(ApiError.NotConfigured, repository.plants())
        assertFailure(ApiError.NotConfigured, repository.testConnection())

        assertTrue(solax.tokenCalls.isEmpty() && solax.plantCalls.isEmpty())
        assertEquals(AuditEvent.ConnectionTest to AuditResult.NotConfigured, lastAudit())
    }

    @Test
    fun `removing credentials clears the store`() = test {
        signedIn(FAKE_TOKEN)
        assertTrue(repository.hasCredentials.first())

        repository.removeCredentials()

        assertFalse(repository.hasCredentials.first())
        assertNull(store.token())
        assertEquals(AuditEvent.CredentialsRemoved to AuditResult.Success, lastAudit())
    }

    @Test
    fun `redirects are not followed, so the other server receives nothing`() = test {
        MockWebServer().use { other ->
            other.start()
            // 307 and 308 would repeat the POST with the Client Secret in it.
            for (status in listOf(302, 307, 308)) {
                val redirect = MockResponse.Builder().code(status).addHeader("Location", other.url("/").toString()).build()
                solax.onToken = { redirect }
                assertFailure(ApiError.Unexpected, repository.connect(credentials))
                assertPlantsFail("HTTP $status", ApiError.Unexpected) { redirect }
                store.clear()
            }
            assertEquals(0, other.requestCount)
        }
    }

    // Redaction

    @Test
    fun `secrets, tokens and plant names never reach the audit log or its export`() = test {
        val results = mutableListOf<ApiResult<Any>>()
        results += repository.connect(credentials)
        results += repository.testConnection()
        for (reply in listOf(failure(10402), failure(10406), failure(98765), http(500, FAKE_SECRET), http(200, FAKE_TOKEN))) {
            solax.onPlants = { reply }
            results += repository.testConnection()
        }
        for (reply in listOf(failure(10400), http(500, FAKE_SECRET), http(200, FAKE_TOKEN))) {
            solax.onToken = { reply }
            results += repository.connect(credentials)
        }
        repository.removeCredentials()

        val entries = audit.entries.first()
        val csv = audit.exportCsv()
        assertEquals("Both outcomes must be covered", 2, results.count { it is ApiResult.Success })
        assertTrue(entries.any { it.event == AuditEvent.CredentialsSaved })
        for (secret in listOf(FAKE_CLIENT_ID, FAKE_SECRET, FAKE_TOKEN, FAKE_PLANT, solax.baseUrl)) {
            assertFalse(entries.toString().contains(secret, ignoreCase = true))
            assertFalse(csv.contains(secret, ignoreCase = true))
            assertFalse(results.toString().contains(secret, ignoreCase = true))
        }
        val row = Regex("""\d{4}-\d\d-\d\dT[\d:.]+Z,(\w+),(\w+)""")
        val rows = csv.trimEnd().lines().drop(1)
        assertEquals(entries.size, rows.size)
        for (line in rows) {
            val (event, result) = requireNotNull(row.matchEntire(line)) { "Not a fixed-code row" }.destructured
            AuditEvent.valueOf(event)
            AuditResult.valueOf(result)
        }
    }

    // Helpers

    private fun test(block: suspend CoroutineScope.() -> Unit) = runBlocking { block() }

    private suspend fun signedIn(token: String, left: Duration = Duration.ofDays(10)) =
        store.save(credentials, Token(token, NOW.plus(left).toEpochMilli()))

    private fun authorizations() = solax.plantCalls.map { it.headers["Authorization"] }

    private suspend fun lastAudit() = audit.entries.first().first().let { it.event to it.result }

    private fun assertFailure(error: ApiError, result: ApiResult<*>) = assertEquals(ApiResult.Failure(error), result)

    private suspend fun assertPlantsFail(name: String, error: ApiError, reply: () -> MockResponse) {
        signedIn(FAKE_TOKEN)
        solax.plantCalls.clear()
        solax.onPlants = { reply() }

        assertEquals(name, ApiResult.Failure(error), repository.plants())

        // OkHttp may try a second local address after a dropped connection, so only replies are counted.
        if (error != ApiError.Offline) assertEquals(name, 1, solax.plantCalls.size)
        val event = if (error == ApiError.RateLimited) AuditEvent.RateLimit else AuditEvent.ApiError
        assertEquals(name, event to AuditResult.valueOf(error.name), lastAudit())
    }

    private fun slowTokenReply(): MockResponse =
        tokenReply().newBuilder().headersDelay(500, TimeUnit.MILLISECONDS).build()

    private suspend fun CoroutineScope.parallelPlants() =
        List(8) { async(Dispatchers.IO) { repository.plants() } }.awaitAll()
}
