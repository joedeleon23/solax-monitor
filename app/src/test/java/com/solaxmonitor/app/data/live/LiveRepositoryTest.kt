package com.solaxmonitor.app.data.live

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
import com.solaxmonitor.app.data.NOW
import com.solaxmonitor.app.data.SolaxRepository
import com.solaxmonitor.app.data.api.ApiError
import com.solaxmonitor.app.data.audit.AuditEvent
import com.solaxmonitor.app.data.audit.AuditLog
import com.solaxmonitor.app.data.audit.AuditResult
import com.solaxmonitor.app.data.createSolaxService
import com.solaxmonitor.app.data.credentials.Credentials
import com.solaxmonitor.app.data.credentials.Token
import com.solaxmonitor.app.data.devicesReply
import com.solaxmonitor.app.data.failure
import com.solaxmonitor.app.data.http
import com.solaxmonitor.app.data.inverterJson
import com.solaxmonitor.app.data.liveReply
import com.solaxmonitor.app.data.plantsReply
import java.time.Clock
import java.time.Duration
import java.time.ZoneOffset
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.RecordedRequest
import mockwebserver3.SocketEffect
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The real repositories, Retrofit service and audit log, against a local server. Timing is in LiveRefreshTest. */
class LiveRepositoryTest {
    private val solax = FakeSolax()
    private val credentials = FakeCredentialStore()
    private val store = FakeLiveStore()
    private val clock = Clock.fixed(NOW, ZoneOffset.UTC)
    private val audit = AuditLog(FakeAuditDao(), clock)
    private val repository = newRepository()
    private val onlyInverter = Selection("1", FAKE_PLANT, FAKE_SN, FAKE_MODEL)

    @After
    fun closeServer() = solax.close()

    @Test
    fun `the only plant and inverter are chosen automatically and read`() = test {
        repository.refresh()

        assertEquals(RefreshStatus(), repository.status.value)
        assertEquals(onlyInverter, repository.selection.first())
        assertEquals(
            LiveSnapshot(
                OperatingMode.OffGrid, 1_200.5, 450.0, 0.0, 700.0, 80.0, 12.0, 3_456.5, NOW.toEpochMilli(), NOW.toEpochMilli(),
                pvInputWatts = listOf(900.0, 300.5), acWatts = 450.0,
            ),
            repository.snapshot.first()?.copy(details = LiveDetails()),
        )
        val details = repository.snapshot.first()?.details
        assertEquals(5.5, details?.pvCapacityKwp)
        assertEquals(EnergyTotals(5.0, 1.8, 0.0, null, 500.0, 450.0, 70.0, 0.0), details?.energy)
        assertEquals(mapOf("plantId" to "1", "businessType" to "1"), query(solax.totalsCalls.single()))
    }

    @Test
    fun `requests carry exactly the documented parameters`() = test {
        repository.refresh()

        assertEquals(mapOf("businessType" to "1"), query(solax.plantCalls.single()))
        assertEquals(
            mapOf("plantId" to "1", "businessType" to "1", "deviceType" to "1"),
            query(solax.deviceCalls.single()),
        )
        assertEquals(
            mapOf("snList" to FAKE_SN, "businessType" to "1", "deviceType" to "1"),
            query(solax.inverterLiveCalls.single()),
        )
        // Batteries are asked for by inverter serial number.
        assertEquals(
            mapOf("snList" to FAKE_SN, "businessType" to "1", "deviceType" to "2", "requestSnType" to "1"),
            query(solax.batteryLiveCalls.single()),
        )
    }

    @Test
    fun `a saved choice is not looked up again`() = test {
        repeat(2) { repository.refresh() }

        assertEquals(1, solax.plantCalls.size)
        assertEquals(1, solax.deviceCalls.size)
        assertEquals(2, solax.inverterLiveCalls.size)
    }

    @Test
    fun `the owner has to choose unless there is exactly one plant and one inverter`() = test {
        for (plants in listOf(emptyList(), listOf("1", "2"))) {
            solax.onPlants = { plantsReply(plants) }
            assertNeedsSelection("Plants $plants")
        }
        solax.onPlants = { plantsReply() }
        for (inverters in listOf(emptyList(), listOf(FAKE_SN, "FAKE-SN-2"))) {
            solax.onDevices = { devicesReply(inverters) }
            assertNeedsSelection("Inverters $inverters")
        }
    }

    @Test
    fun `the typed plant name picks one of several plants, on any page`() = test {
        solax.onPlants = {
            val page = it.url.queryParameter("pageNo") ?: "1"
            plantsReply(listOf("${page}0", "${page}1"), pages = 3) { id -> "Plant $id" }
        }
        for ((typed, expected) in listOf(" plant 31 " to "31", "Plant 10" to "10", "Plant 3" to null, "" to null)) {
            credentials.save(
                Credentials(solax.baseUrl, FAKE_CLIENT_ID, FAKE_SECRET, typed),
                Token(OLD_TOKEN, NOW.plus(Duration.ofDays(10)).toEpochMilli()),
            )
            store.forgetPlant()
            val repository = newRepository()
            repository.refresh()
            assertEquals(typed, expected, store.selection.first()?.plantId)
            assertEquals(typed, expected == null, repository.status.value.needsSelection)
        }
        assertEquals(listOf(null, "2", "3"), solax.plantCalls.take(3).map { it.url.queryParameter("pageNo") })
    }

    @Test
    fun `a large account is not read again and again while a choice is needed`() = test {
        solax.onPlants = { plantsReply(listOf("1", "2"), pages = 40) }
        repeat(3) { repository.refresh() }
        assertEquals(1, solax.plantCalls.size)
        assertTrue(repository.status.value.needsSelection)

        repository.select(onlyInverter)
        assertEquals("Only the chosen plant is read for its PV size", "1", solax.plantCalls.last().url.queryParameter("plantId"))
        assertEquals(2, solax.plantCalls.size)
        assertEquals(5.5, store.snapshot.first()?.details?.pvCapacityKwp)
    }

    @Test
    fun `a manual choice is saved, audited and read at once`() = test {
        solax.onPlants = { plantsReply(listOf("1", "2")) }
        repository.refresh()
        val choice = Selection("2", FAKE_PLANT, "FAKE-SN-2", FAKE_MODEL)

        repository.select(choice)

        assertEquals(RefreshStatus(), repository.status.value)
        assertEquals(choice, store.selection.first())
        assertNotNull(store.snapshot.first())
        assertEquals("FAKE-SN-2", query(solax.inverterLiveCalls.single())["snList"])
        assertEquals(listOf(AuditEvent.SettingsChanged to AuditResult.Success), auditCodes())
    }

    @Test
    fun `going on-grid between two refreshes changes the mode and the load source by itself`() = test {
        repository.refresh()
        val offGrid = store.snapshot.first()
        solax.onInverterLive = { liveReply(inverterJson(status = 102, totalActivePower = 800, gridPower = 300)) }
        repository.refresh()
        val normal = store.snapshot.first()

        assertEquals(OperatingMode.OffGrid to 450.0, offGrid?.mode to offGrid?.loadWatts)
        assertEquals(OperatingMode.Normal to 500.0, normal?.mode to normal?.loadWatts)
    }

    @Test
    fun `a failure is reported and the last reading stays`() = test {
        repository.refresh()
        val before = store.snapshot.first()
        val dropped = MockResponse.Builder().onResponseStart(SocketEffect.CloseSocket()).build()
        val cases = listOf(
            dropped to ApiError.Offline,
            failure(10402) to ApiError.Authentication,
            failure(10403) to ApiError.Permission,
            failure(10406) to ApiError.RateLimited,
            failure(11500) to ApiError.Server,
            http(200, "<html>busy</html>") to ApiError.Unexpected,
            http(200, """{"code":10000}""") to ApiError.Unexpected,
        )
        for ((reply, error) in cases) {
            solax.onInverterLive = { reply }
            assertFailedRefresh(error, before)
            solax.onInverterLive = { liveReply(inverterJson(status = 102)) }
            solax.onBatteriesLive = { reply }
            assertFailedRefresh(error, before)
        }
        solax.onInverterLive = { liveReply() }
        assertFailedRefresh(ApiError.Unexpected, before)
    }

    @Test
    fun `without plant totals the live values are still saved, and only a request limit is reported`() = test {
        solax.onTotals = { failure(11500) }
        repository.refresh()
        assertNull(repository.status.value.error)
        assertEquals(1_200.5, store.snapshot.first()?.pvWatts)
        assertNull(store.snapshot.first()?.details?.energy)

        solax.onTotals = { failure(10406) }
        repository.refresh()
        assertEquals(ApiError.RateLimited, repository.status.value.error)
        assertNotNull(repository.status.value.pausedUntilMillis)
    }

    @Test
    fun `nothing else is asked once the plant totals reach the request limit`() = test {
        store.select(onlyInverter)
        solax.onTotals = { failure(10406) }
        repository.refresh()

        assertEquals(ApiError.RateLimited, repository.status.value.error)
        assertTrue(solax.plantCalls.isEmpty())
    }

    @Test
    fun `the PV size is looked up once, also for an earlier choice`() = test {
        store.select(onlyInverter)
        repeat(3) { repository.refresh() }

        assertEquals(1, solax.plantCalls.size)
        assertEquals(5.5, store.snapshot.first()?.details?.pvCapacityKwp)
    }

    @Test
    fun `a success clears the error`() = test {
        solax.onInverterLive = { failure(11500) }
        repository.refresh()
        assertEquals(ApiError.Server, repository.status.value.error)

        solax.onInverterLive = { liveReply(inverterJson()) }
        repository.refresh()
        assertEquals(RefreshStatus(), repository.status.value)
    }

    @Test
    fun `a rejected token is renewed once and the reading still arrives`() = test {
        solax.onInverterLive = {
            if (it.headers["Authorization"] == "bearer $OLD_TOKEN") failure(10402) else liveReply(inverterJson())
        }
        repository.refresh()

        assertEquals(RefreshStatus(), repository.status.value)
        assertNotNull(store.snapshot.first())
        assertEquals(1, solax.tokenCalls.size)
        assertEquals(2, solax.inverterLiveCalls.size)
        assertEquals("bearer $FAKE_TOKEN", solax.batteryLiveCalls.single().headers["Authorization"])
    }

    @Test
    fun `without credentials nothing is sent`() = test {
        credentials.clear()

        repository.refresh()

        assertEquals(ApiError.NotConfigured, repository.status.value.error)
        assertTrue(solax.tokenCalls.isEmpty() && solax.plantCalls.isEmpty() && solax.inverterLiveCalls.isEmpty())
    }

    @Test
    fun `serial numbers, plant names and tokens never reach the audit log or its export`() = test {
        repository.refresh()
        repository.select(Selection("2", FAKE_PLANT, "FAKE-SN-2", FAKE_MODEL))
        val statuses = mutableListOf<RefreshStatus>()
        for (reply in listOf(failure(10402), failure(10406), failure(98765), http(500, FAKE_SN), http(200, FAKE_SN))) {
            solax.onInverterLive = { reply }
            statuses += newRepository().apply { refresh() }.status.value
        }

        assertTrue(statuses.all { it.error != null })
        val events = auditCodes().map { it.first }.toSet()
        assertEquals(
            setOf(AuditEvent.SettingsChanged, AuditEvent.TokenRefresh, AuditEvent.ApiError, AuditEvent.RateLimit),
            events,
        )
        val outputs = listOf(audit.entries.first().toString(), audit.exportCsv(), statuses.toString())
        val secrets = listOf(
            FAKE_SN, "FAKE-SN-2", FAKE_BATTERY_SN, FAKE_PLANT, FAKE_MODEL, OLD_TOKEN, FAKE_TOKEN, FAKE_CLIENT_ID,
            FAKE_SECRET, solax.baseUrl,
        )
        for (secret in secrets) for (output in outputs) assertFalse(secret, output.contains(secret, ignoreCase = true))
        // Every row is a time and two fixed codes, so nothing else fits in it.
        for (line in audit.exportCsv().trimEnd().lines().drop(1)) {
            val columns = line.split(",")
            assertEquals(3, columns.size)
            assertEquals(NOW.toString(), columns[0])
            AuditEvent.valueOf(columns[1])
            AuditResult.valueOf(columns[2])
        }
    }

    // Helpers

    private fun test(block: suspend () -> Unit) = runBlocking {
        credentials.save(
            Credentials(solax.baseUrl, FAKE_CLIENT_ID, FAKE_SECRET),
            Token(OLD_TOKEN, NOW.plus(Duration.ofDays(10)).toEpochMilli()),
        )
        block()
    }

    /** Same stores, but no memory of an earlier rate limit. */
    private fun newRepository() =
        LiveRepository(SolaxRepository(createSolaxService(), credentials, audit, clock), store, audit, clock)

    private fun query(request: RecordedRequest): Map<String, String?> =
        request.url.queryParameterNames.associateWith { request.url.queryParameter(it) }

    private suspend fun auditCodes() = audit.entries.first().map { it.event to it.result }

    private suspend fun assertNeedsSelection(name: String) {
        val repository = newRepository()
        repository.refresh()
        assertEquals(name, RefreshStatus(needsSelection = true), repository.status.value)
        assertNull(name, store.selection.first())
        assertTrue(name, solax.inverterLiveCalls.isEmpty())
    }

    private suspend fun assertFailedRefresh(error: ApiError, reading: LiveSnapshot?) {
        val status = newRepository().apply { refresh() }.status.value
        assertEquals(error, status.error)
        assertFalse(status.refreshing)
        assertNotNull(reading)
        assertEquals("$error", reading, store.snapshot.first())
    }

    private companion object {
        const val OLD_TOKEN = "FAKE-OLD-TOKEN"
    }
}
