package com.solaxmonitor.app.data.history

import com.solaxmonitor.app.data.FAKE_BATTERY_SN
import com.solaxmonitor.app.data.FAKE_CLIENT_ID
import com.solaxmonitor.app.data.FAKE_MODEL
import com.solaxmonitor.app.data.FAKE_PLANT
import com.solaxmonitor.app.data.FAKE_SECRET
import com.solaxmonitor.app.data.FAKE_SN
import com.solaxmonitor.app.data.FAKE_TOKEN
import com.solaxmonitor.app.data.FakeAuditDao
import com.solaxmonitor.app.data.FakeCredentialStore
import com.solaxmonitor.app.data.FakeLiveStore
import com.solaxmonitor.app.data.FakeSolax
import com.solaxmonitor.app.data.SolaxRepository
import com.solaxmonitor.app.data.api.ApiError
import com.solaxmonitor.app.data.api.ApiResult
import com.solaxmonitor.app.data.audit.AuditEvent
import com.solaxmonitor.app.data.audit.AuditLog
import com.solaxmonitor.app.data.audit.AuditResult
import com.solaxmonitor.app.data.createSolaxService
import com.solaxmonitor.app.data.credentials.Credentials
import com.solaxmonitor.app.data.credentials.Token
import com.solaxmonitor.app.data.failure
import com.solaxmonitor.app.data.http
import com.solaxmonitor.app.data.inverterJson
import com.solaxmonitor.app.data.live.LiveRepository
import com.solaxmonitor.app.data.live.RefreshStatus
import com.solaxmonitor.app.data.live.Selection
import com.solaxmonitor.app.data.liveReply
import com.solaxmonitor.app.data.statsReply
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.TimeZone
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import mockwebserver3.MockResponse
import mockwebserver3.RecordedRequest
import mockwebserver3.SocketEffect
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The real repositories, Retrofit service and audit log, against a local server. The phone is in UTC unless a test says otherwise. */
class HistoryRepositoryTest {
    private val phoneZone = TimeZone.getDefault()
    private val clock = object : Clock() {
        var now: Instant = Instant.parse("2026-12-24T15:00:00Z")

        override fun instant(): Instant = now
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId): Clock = this
    }
    private val server = FakeSolax()
    private val credentials = FakeCredentialStore()
    private val store = FakeLiveStore()
    private val audit = AuditLog(FakeAuditDao(), clock)
    private val solax = SolaxRepository(createSolaxService(), credentials, audit, clock)
    private val live = LiveRepository(solax, store, audit, clock)
    private val history = HistoryRepository(solax, live, clock)

    private val chosen = Selection("1", FAKE_PLANT, FAKE_SN, FAKE_MODEL)
    private val other = Selection("2", FAKE_PLANT, "FAKE-SN-2", FAKE_MODEL)
    private val today = LocalDate.of(2026, 12, 24)
    private val yesterday = LocalDate.of(2026, 12, 23)
    private val december = YearMonth.of(2026, 12)

    @Before
    fun usePhoneInUtc() = TimeZone.setDefault(TimeZone.getTimeZone("UTC"))

    @After
    fun cleanUp() {
        TimeZone.setDefault(phoneZone)
        server.close()
    }

    // Day

    @Test
    fun `a past day is asked for in two windows`() = test {
        history.day(yesterday)

        assertWindows(
            "2026-12-23T00:00:00Z" to "2026-12-23T11:59:59.999Z",
            "2026-12-23T12:00:00Z" to "2026-12-23T23:59:59.999Z",
        )
    }

    @Test
    fun `today ends now, and needs one window until noon`() = test {
        val morning = "2026-12-24T00:00:00Z"
        val cases = mapOf(
            "2026-12-24T09:30:00Z" to listOf(morning to "2026-12-24T09:29:59.999Z"),
            "2026-12-24T12:00:00Z" to listOf(morning to "2026-12-24T11:59:59.999Z"),
            "2026-12-24T15:00:00Z" to
                listOf(morning to "2026-12-24T11:59:59.999Z", "2026-12-24T12:00:00Z" to "2026-12-24T14:59:59.999Z"),
        )
        for ((now, windows) in cases) {
            clearCalls()
            clock.now = Instant.parse(now)
            history.day(today)
            assertWindows(*windows.toTypedArray())
        }
    }

    @Test
    fun `a future day is empty and sends nothing`() = test {
        assertEquals(ApiResult.Success(emptyList<PowerPoint>()), history.day(today.plusDays(1)))
        assertEquals(0, requests())
    }

    @Test
    fun `days of 23 and 25 hours are covered completely`() = test {
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Berlin"))

        history.day(LocalDate.of(2026, 3, 29))
        assertWindows(
            "2026-03-28T23:00:00Z" to "2026-03-29T10:59:59.999Z",
            "2026-03-29T11:00:00Z" to "2026-03-29T21:59:59.999Z",
        )

        clearCalls()
        history.day(LocalDate.of(2026, 10, 25))
        assertWindows(
            "2026-10-24T22:00:00Z" to "2026-10-25T09:59:59.999Z",
            "2026-10-25T10:00:00Z" to "2026-10-25T21:59:59.999Z",
            "2026-10-25T22:00:00Z" to "2026-10-25T22:59:59.999Z",
        )
    }

    @Test
    fun `day requests carry exactly the documented parameters`() = test {
        clock.now = Instant.parse("2026-12-24T09:30:00Z")
        history.day(today)

        val common = mapOf(
            "snList" to FAKE_SN, "startTime" to millis("2026-12-24T00:00:00Z"), "endTime" to millis("2026-12-24T09:29:59.999Z"),
            "timeInterval" to "15", "businessType" to "1",
        )
        assertEquals(common + ("deviceType" to "1"), query(server.inverterHistoryCalls.single()))
        // Batteries are asked for by inverter serial number.
        assertEquals(common + mapOf("deviceType" to "2", "requestSnType" to "1"), query(server.batteryHistoryCalls.single()))
    }

    @Test
    fun `both windows end up in one list`() = test {
        server.onInverterHistory = {
            val time = if (server.inverterHistoryCalls.size == 1) "2026-12-23 11:45:00" else "2026-12-23 12:00:00"
            liveReply(inverterJson().replace("2026-01-02 11:04:05", time))
        }
        server.onBatteryHistory = {
            if (server.batteryHistoryCalls.size == 1) liveReply()
            else liveReply("""{"plantLocalTime":"2026-12-23 12:00:09","batterySOC":80,"chargeDischargePower":-700}""")
        }

        assertEquals(
            ApiResult.Success(
                listOf(
                    PowerPoint(705, 1_200.5, 450.0, 0.0, null, null),
                    PowerPoint(720, 1_200.5, 450.0, 0.0, -700.0, 80.0),
                ),
            ),
            history.day(yesterday),
        )
    }

    @Test
    fun `a failure in the second window fails the day and is not cached`() = test {
        server.onInverterHistory = { if (server.inverterHistoryCalls.size == 2) failure(11500) else liveReply() }
        assertEquals(ApiResult.Failure(ApiError.Server), history.day(yesterday))

        clearCalls()
        server.onInverterHistory = { liveReply() }
        server.onBatteryHistory = { if (server.batteryHistoryCalls.size == 2) failure(11500) else liveReply() }
        assertEquals(ApiResult.Failure(ApiError.Server), history.day(yesterday))

        clearCalls()
        server.onBatteryHistory = { liveReply() }
        assertTrue(history.day(yesterday) is ApiResult.Success)
        assertEquals("Everything is asked for again", 4, requests())
    }

    // Month and year

    @Test
    fun `month and year send exactly the documented body`() = test {
        history.month(december)
        history.year(2026)

        assertEquals(listOf("POST", "POST"), server.statsCalls.map { it.method })
        assertEquals(
            listOf(
                """{"plantId":"1","dateType":2,"date":"2026-12","businessType":1}""",
                """{"plantId":"1","dateType":1,"date":"2026","businessType":1}""",
            ).map(Json::parseToJsonElement),
            server.statsCalls.map { Json.parseToJsonElement(it.body?.utf8().orEmpty()) },
        )
    }

    @Test
    fun `rows are sorted by day or month, zero stays zero and null stays null`() = test {
        server.onStats = {
            statsReply(
                """{"date":"2026-12-10","pvGeneration":null}""",
                """{"date":"2026-12-05","pvGeneration":12.5,"loadConsumption":0,"importEnergy":1,"exportEnergy":2,
                   "batteryCharged":3,"batteryDischarged":4,"futureField":"x"}""",
            )
        }
        assertEquals(
            ApiResult.Success(listOf(EnergyBar(5, 12.5, 0.0, 1.0, 2.0, 3.0, 4.0), emptyBar(10))),
            history.month(december),
        )

        server.onStats = { statsReply("""{"date":"2026-11"}""", """{"date":"2026-08"}""") }
        assertEquals(ApiResult.Success(listOf(emptyBar(8), emptyBar(11))), history.year(2026))
    }

    @Test
    fun `rows without a readable date are dropped`() = test {
        server.onStats = { rowsDated("", "yesterday", "2026-12-", "2026-12-xx", "2026-12-05") }

        assertEquals(ApiResult.Success(listOf(emptyBar(5))), history.month(december))
    }

    @Test
    fun `rows with a date that does not exist are dropped`() = test {
        server.onStats = { rowsDated("2026", "2026-12-00", "2026-12-32", "2026-12-05") }
        assertEquals(ApiResult.Success(listOf(emptyBar(5))), history.month(december))

        server.onStats = { rowsDated("2026", "2026-00", "2026-13", "2026-08") }
        assertEquals(ApiResult.Success(listOf(emptyBar(8))), history.year(2026))
    }

    // Cache

    @Test
    fun `a finished period is asked for once`() = test {
        for (load in loads(yesterday, YearMonth.of(2026, 11), 2025)) {
            clearCalls()
            load()
            val once = requests()
            clock.now += Duration.ofDays(30)
            load()

            assertTrue(once > 0)
            assertEquals(once, requests())
        }
    }

    @Test
    fun `the current period is asked for again after five minutes`() = test {
        val start = clock.now
        for (load in loads(today, december, 2026)) {
            clearCalls()
            clock.now = start
            load()
            val once = requests()

            clock.now = start + Duration.ofMinutes(5) - Duration.ofMillis(1)
            load()
            assertEquals("Too early", once, requests())

            clock.now = start + Duration.ofMinutes(5)
            load()
            assertEquals(2 * once, requests())
        }
    }

    @Test
    fun `a period is final only when it ended more than an hour ago`() = test {
        val hourAfterTheEnd = Instant.parse("2027-01-01T01:00:00Z")
        for (load in loads(LocalDate.of(2026, 12, 31), december, 2026)) {
            clearCalls()
            clock.now = hourAfterTheEnd
            load()
            val once = requests()

            clock.now = hourAfterTheEnd + Duration.ofMinutes(5)
            load()
            assertEquals("Late values may have arrived", 2 * once, requests())

            clock.now = hourAfterTheEnd + Duration.ofDays(30)
            load()
            assertEquals("Final now", 2 * once, requests())
        }
    }

    @Test
    fun `another selection has its own entries`() = test {
        suspend fun loadBoth() {
            history.day(yesterday)
            history.month(YearMonth.of(2026, 11))
        }
        loadBoth()
        clearCalls()

        store.select(other)
        loadBoth()
        assertEquals(setOf<String?>("FAKE-SN-2"), server.inverterHistoryCalls.map { query(it)["snList"] }.toSet())
        assertTrue(server.statsCalls.single().body?.utf8().orEmpty().contains(""""plantId":"2""""))

        clearCalls()
        store.select(chosen)
        loadBoth()
        assertEquals("The first selection is still cached", 0, requests())
    }

    @Test
    fun `at most 60 periods are kept, and the least recently used goes first`() = test {
        for (year in 1901..1960) history.year(year)
        history.year(1901)
        assertEquals(60, requests())

        history.year(1961)
        history.year(1901)
        assertEquals("1901 was used recently", 61, requests())
        history.year(1902)
        assertEquals("1902 had to go", 62, requests())
    }

    @Test
    fun `failures are not cached`() = test {
        val november = YearMonth.of(2026, 11)
        val cases = listOf(
            MockResponse.Builder().onResponseStart(SocketEffect.CloseSocket()).build() to ApiError.Offline,
            failure(10403) to ApiError.Permission,
            failure(11500) to ApiError.Server,
            http(200, "<html>busy</html>") to ApiError.Unexpected,
            http(200, """{"code":10000}""") to ApiError.Unexpected,
        )
        for ((reply, error) in cases) {
            server.onStats = { reply }
            assertEquals(ApiResult.Failure(error), history.month(november))
        }

        server.onStats = { rowsDated("2026-11-05") }
        assertEquals(ApiResult.Success(listOf(emptyBar(5))), history.month(november))
    }

    // Tokens

    @Test
    fun `an expired or rejected token is renewed once for the whole day`() = test {
        for ((date, expires) in listOf(yesterday to 0L, yesterday.minusDays(1) to Long.MAX_VALUE)) {
            clearCalls()
            server.tokenCalls.clear()
            signIn(expires)
            server.onInverterHistory = {
                if (it.headers["Authorization"] == "bearer $OLD_TOKEN") failure(10402) else liveReply()
            }

            assertTrue(history.day(date) is ApiResult.Success)

            assertEquals(1, server.tokenCalls.size)
            assertEquals(List(2) { "bearer $FAKE_TOKEN" }, server.batteryHistoryCalls.map { it.headers["Authorization"] })
        }
    }

    // Rate limit

    @Test
    fun `a rate limit on any history call pauses everything`() = test {
        val limits = listOf<() -> Unit>(
            { server.onInverterHistory = { failure(10406) } },
            { server.onBatteryHistory = { failure(10406) } },
            { server.onStats = { failure(10406) } },
        )
        for ((index, limit) in limits.withIndex()) {
            limit()
            val limited = if (index < 2) history.day(yesterday) else history.month(december)
            assertEquals(RATE_LIMITED, limited)
            assertEquals(clock.millis() + Duration.ofMinutes(15).toMillis(), live.status.value.pausedUntilMillis)

            clearCalls()
            clock.now += Duration.ofMinutes(15) - Duration.ofMillis(1)
            live.refresh()
            for (load in loads(yesterday, december, 2026)) assertEquals(RATE_LIMITED, load())
            assertEquals("Nothing may be sent during the pause", 0, requests())

            clock.now += Duration.ofMillis(1)
            server.onInverterHistory = { liveReply() }
            server.onBatteryHistory = { liveReply() }
            live.refresh()
            assertEquals(RefreshStatus(), live.status.value)
            assertNotNull(store.snapshot.first())
        }
    }

    @Test
    fun `a rate limit on the live refresh pauses history, but cached periods stay available`() = test {
        val cached = history.day(yesterday)
        server.onInverterLive = { failure(10406) }
        live.refresh()
        clearCalls()

        assertEquals(cached, history.day(yesterday))
        for (load in loads(today, december, 2026)) assertEquals(RATE_LIMITED, load())
        assertEquals(0, requests())
    }

    // Selection and redaction

    @Test
    fun `without a selection every list is empty and nothing is sent`() = test {
        store.forgetPlant()

        for (load in loads(yesterday, december, 2026)) assertEquals(ApiResult.Success(emptyList<Any>()), load())
        assertEquals(0, requests())
        assertTrue(server.tokenCalls.isEmpty())
    }

    @Test
    fun `serial numbers, plant names and tokens never reach the audit log or its export`() = test {
        val results = mutableListOf<ApiResult<Any>>()
        for (load in loads(yesterday, december, 2026)) results += load()
        store.select(other)
        for (reply in listOf(failure(10402), failure(98765), http(500, FAKE_SN), http(200, FAKE_PLANT), failure(10406))) {
            server.onInverterHistory = { reply }
            server.onStats = { reply }
            results += history.day(yesterday)
            results += history.month(december)
        }
        live.refresh()

        assertEquals("Both outcomes must be covered", 3, results.count { it is ApiResult.Success })
        val entries = audit.entries.first()
        assertEquals(setOf(AuditEvent.TokenRefresh, AuditEvent.ApiError, AuditEvent.RateLimit), entries.map { it.event }.toSet())
        val csv = audit.exportCsv()
        val outputs = listOf(entries.toString(), csv, results.toString(), live.status.value.toString())
        val secrets = listOf(
            FAKE_SN, "FAKE-SN-2", FAKE_BATTERY_SN, FAKE_PLANT, FAKE_MODEL, OLD_TOKEN, FAKE_TOKEN, FAKE_CLIENT_ID,
            FAKE_SECRET, server.baseUrl,
        )
        for (secret in secrets) for (output in outputs) assertFalse(secret, output.contains(secret, ignoreCase = true))
        // Every row is a time and two fixed codes, so nothing else fits in it.
        for (line in csv.trimEnd().lines().drop(1)) {
            val columns = line.split(",")
            assertEquals(3, columns.size)
            Instant.parse(columns[0])
            AuditEvent.valueOf(columns[1])
            AuditResult.valueOf(columns[2])
        }
    }

    // Home energy

    @Test
    fun `home energy belongs to one inverter and one day`() = test {
        clock.now = Instant.parse("2026-01-02T15:00:00Z") // The day in inverterJson().
        server.onInverterHistory = { liveReply(inverterJson()) }
        history.updateHomeToday()
        assertEquals(0.1125, history.homeKwhToday.first()) // One point of 450 W for 15 minutes.

        clock.now = Instant.parse("2026-01-03T00:01:00Z")
        assertEquals(null, history.homeKwhToday.first())

        clock.now = Instant.parse("2026-01-02T15:01:00Z")
        store.select(other)
        assertEquals(null, history.homeKwhToday.first())
        server.onInverterHistory = { failure(11500) }
        history.updateHomeToday()
        assertEquals(null, history.homeKwhToday.first())
    }

    @Test
    fun `home energy is asked for every 15 minutes, and every 5 after a failure`() = test {
        clock.now = Instant.parse("2026-01-02T09:00:00Z")
        server.onInverterHistory = { liveReply(inverterJson()) }
        suspend fun sentAfter(minutes: Long): Boolean {
            clearCalls()
            clock.now += Duration.ofMinutes(minutes)
            history.updateHomeToday()
            return requests() > 0
        }
        assertTrue(sentAfter(0))
        assertFalse(sentAfter(14))
        server.onInverterHistory = { failure(11500) }
        assertTrue(sentAfter(1))
        assertEquals("The last value stays", 0.1125, history.homeKwhToday.first())
        assertFalse(sentAfter(4))
        assertTrue(sentAfter(1))
    }

    // Helpers

    private fun test(block: suspend () -> Unit) = runBlocking {
        signIn(expiresAtMillis = Long.MAX_VALUE)
        store.select(chosen)
        block()
    }

    private suspend fun signIn(expiresAtMillis: Long) =
        credentials.save(Credentials(server.baseUrl, FAKE_CLIENT_ID, FAKE_SECRET), Token(OLD_TOKEN, expiresAtMillis))

    private fun loads(day: LocalDate, month: YearMonth, year: Int) = listOf<suspend () -> ApiResult<List<Any>>>(
        { history.day(day) },
        { history.month(month) },
        { history.year(year) },
    )

    private fun dataCalls() =
        listOf(server.inverterHistoryCalls, server.batteryHistoryCalls, server.statsCalls, server.inverterLiveCalls, server.batteryLiveCalls)

    private fun requests() = dataCalls().sumOf { it.size }

    private fun clearCalls() = dataCalls().forEach { it.clear() }

    private fun query(request: RecordedRequest): Map<String, String?> =
        request.url.queryParameterNames.associateWith { request.url.queryParameter(it) }

    private fun millis(time: String) = Instant.parse(time).toEpochMilli().toString()

    /** Start and end of every request, for the inverter and the battery. */
    private fun assertWindows(vararg expected: Pair<String, String>) {
        for (calls in listOf(server.inverterHistoryCalls, server.batteryHistoryCalls)) {
            val windows = calls.map { query(it) }.map { time(it["startTime"]) to time(it["endTime"]) }
            assertEquals(expected.toList(), windows)
        }
    }

    private fun time(millis: String?) = Instant.ofEpochMilli(requireNotNull(millis).toLong()).toString()

    private fun rowsDated(vararg dates: String) = statsReply(*dates.map { """{"date":"$it"}""" }.toTypedArray())

    private fun emptyBar(period: Int) = EnergyBar(period, null, null, null, null, null, null)

    private companion object {
        const val OLD_TOKEN = "FAKE-OLD-TOKEN"
        val RATE_LIMITED = ApiResult.Failure(ApiError.RateLimited)
    }
}
