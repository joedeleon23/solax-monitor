package com.solaxmonitor.app.data.live

import com.solaxmonitor.app.data.FAKE_CLIENT_ID
import com.solaxmonitor.app.data.FAKE_MODEL
import com.solaxmonitor.app.data.FAKE_PLANT
import com.solaxmonitor.app.data.FAKE_SECRET
import com.solaxmonitor.app.data.FAKE_SN
import com.solaxmonitor.app.data.FAKE_TOKEN
import com.solaxmonitor.app.data.FakeAuditDao
import com.solaxmonitor.app.data.FakeCredentialStore
import com.solaxmonitor.app.data.FakeLiveStore
import com.solaxmonitor.app.data.NOW
import com.solaxmonitor.app.data.SolaxRepository
import com.solaxmonitor.app.data.THIRTY_DAYS_SECONDS
import com.solaxmonitor.app.data.api.ApiError
import com.solaxmonitor.app.data.api.ApiResult
import com.solaxmonitor.app.data.api.BatteryLiveDto
import com.solaxmonitor.app.data.api.EnergyStatsDto
import com.solaxmonitor.app.data.api.EnergyStatsRequest
import com.solaxmonitor.app.data.api.Envelope
import com.solaxmonitor.app.data.api.InverterDto
import com.solaxmonitor.app.data.api.InverterLiveDto
import com.solaxmonitor.app.data.api.PageDto
import com.solaxmonitor.app.data.api.PlantDto
import com.solaxmonitor.app.data.api.PlantTotalsDto
import com.solaxmonitor.app.data.api.SolaxService
import com.solaxmonitor.app.data.api.TokenDto
import com.solaxmonitor.app.data.audit.AuditLog
import com.solaxmonitor.app.data.credentials.Credentials
import com.solaxmonitor.app.data.credentials.Token
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** When requests are sent, in virtual time. The service is a hand-written fake, so no real thread is involved. */
@OptIn(ExperimentalCoroutinesApi::class)
class LiveRefreshTest {
    private val scope = TestScope()

    /** Follows the test scheduler. It can also be moved, and it stops a loop that would never end. */
    private val clock = object : Clock() {
        var moved: Duration = Duration.ZERO
        var readingsLeft = Int.MAX_VALUE

        override fun instant(): Instant {
            check(readingsLeft-- > 0) { "The clock is read in an endless loop" }
            return NOW.plusMillis(scope.currentTime + moved.inWholeMilliseconds)
        }

        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId): Clock = this
    }
    private val service = FakeService()
    private val credentials = FakeCredentialStore()
    private val store = FakeLiveStore()
    private val audit = AuditLog(FakeAuditDao(), clock)
    private val solax = SolaxRepository(service, credentials, audit, clock)
    private val repository = LiveRepository(solax, store, audit, clock)

    private val chosen = Selection("1", FAKE_PLANT, FAKE_SN, FAKE_MODEL)
    private val other = Selection("2", FAKE_PLANT, "FAKE-SN-2", FAKE_MODEL)

    // One refresh at a time

    @Test
    fun `parallel refreshes send one set of requests`() = test {
        val gate = CompletableDeferred<Unit>()
        service.beforeLive = { gate.await() }

        val jobs = List(5) { launch { repository.refresh() } }
        runCurrent()
        assertTrue(repository.status.value.refreshing)
        gate.complete(Unit)
        jobs.forEach { it.join() }

        assertEquals(listOf("plants", "inverters", "live $FAKE_SN", "batteries $FAKE_SN", "totals"), service.calls)
        assertEquals(RefreshStatus(), repository.status.value)
    }

    @Test
    fun `a reading is dropped if the choice changes or is removed while it is on its way`() = test {
        for (expected in listOf(other, null)) {
            store.select(chosen)
            val gate = CompletableDeferred<Unit>()
            service.beforeLive = { gate.await() }
            val job = launch { repository.refresh() }
            runCurrent()

            if (expected == null) store.forgetPlant() else store.select(expected)
            gate.complete(Unit)
            job.join()

            assertNull(store.snapshot.first())
            assertEquals(expected, store.selection.first())
        }
    }

    @Test
    fun `a choice made during a refresh is read right after it`() = test {
        store.select(chosen)
        val gate = CompletableDeferred<Unit>()
        service.beforeLive = { gate.await() }
        val first = launch { repository.refresh() }
        runCurrent()
        val second = launch { repository.select(other) }
        runCurrent()
        gate.complete(Unit)
        first.join()
        second.join()

        assertEquals(listOf("live $FAKE_SN", "live FAKE-SN-2"), service.calls.filter { it.startsWith("live") })
        assertEquals(other, store.selection.first())
        assertNotNull(store.snapshot.first())
    }

    @Test
    fun `a plant found while the credentials are removed is not kept`() = test {
        val gate = CompletableDeferred<Unit>()
        service.beforeInverters = { gate.await() }
        val job = launch { repository.refresh() }
        runCurrent()

        solax.removeCredentials()
        store.forgetPlant() // The real credential store does this in the same write.
        gate.complete(Unit)
        job.join()

        assertNull("Plant data must not outlive the credentials", store.selection.first())
    }

    @Test
    fun `a storage failure is an error, not a crash`() = test {
        val broken = object : LiveStore by store {
            override suspend fun saveSnapshot(selection: Selection, snapshot: LiveSnapshot): Unit = throw IOException()
        }
        val repository = LiveRepository(solax, broken, audit, clock)

        repository.refresh()

        assertEquals(RefreshStatus(error = ApiError.Unexpected), repository.status.value)
    }

    // Rate limit

    @Test
    fun `a rate limit pauses, doubles up to two hours, and starts over after a success`() = test {
        store.select(chosen)
        service.liveCode = 10406
        for (pause in listOf(15, 30, 60, 120, 120)) {
            service.calls.clear()
            repository.refresh()
            assertEquals(ApiError.RateLimited, repository.status.value.error)
            assertEquals("$pause minutes", now() + pause.minutes.inWholeMilliseconds, repository.status.value.pausedUntilMillis)

            advanceTimeBy(pause.minutes - 1.milliseconds)
            repository.refresh()
            assertEquals("Nothing may be sent during the pause", 1, service.calls.size)
            assertFalse(repository.status.value.refreshing)
            advanceTimeBy(1.milliseconds)
        }

        service.liveCode = 10000
        repository.refresh()
        assertEquals(RefreshStatus(), repository.status.value)
        assertNotNull(store.snapshot.first())

        service.liveCode = 10405
        repository.refresh()
        assertEquals(now() + 15.minutes.inWholeMilliseconds, repository.status.value.pausedUntilMillis)
    }

    @Test
    fun `a new choice during the pause is saved but sends nothing`() = test {
        store.select(chosen)
        service.liveCode = 10406
        repository.refresh()
        service.calls.clear()

        repository.select(other)

        assertEquals(other, store.selection.first())
        assertTrue(service.calls.isEmpty())
        assertNotNull(repository.status.value.pausedUntilMillis)
    }

    @Test
    fun `a pause started by another request survives a refresh that was already running`() = test {
        store.select(chosen)
        val gate = CompletableDeferred<Unit>()
        service.beforeLive = { gate.await() }
        val job = launch { repository.refresh() }
        runCurrent()

        repository.limited<Unit> { ApiResult.Failure(ApiError.RateLimited) }
        gate.complete(Unit)
        job.join()

        assertEquals(now() + 15.minutes.inWholeMilliseconds, repository.status.value.pausedUntilMillis)
    }

    // Automatic refresh

    @Test
    fun `automatic refresh runs at once and then every five minutes`() = test {
        val auto = launch { repository.autoRefresh() }
        runCurrent()
        assertEquals(1, liveCalls())
        for (expected in 2..4) {
            advanceTimeBy(5.minutes - 1.milliseconds)
            runCurrent()
            assertEquals("Too early", expected - 1, liveCalls())
            advanceTimeBy(1.milliseconds)
            runCurrent()
            assertEquals(expected, liveCalls())
        }

        auto.cancel()
        advanceTimeBy(60.minutes)
        runCurrent()
        assertEquals("Stopped", 4, liveCalls())
    }

    @Test
    fun `leaving and returning does not refresh again before five minutes have passed`() = test {
        launch { repository.autoRefresh() }.also { runCurrent() }.cancel()
        advanceTimeBy(2.minutes)

        val auto = launch { repository.autoRefresh() }
        advanceTimeBy(3.minutes - 1.milliseconds)
        runCurrent()
        assertEquals(1, liveCalls())
        advanceTimeBy(1.milliseconds)
        runCurrent()
        assertEquals(2, liveCalls())
        auto.cancel()
    }

    @Test
    fun `a new reading is looked for only when it is due, and read completely only when it is there`() = test {
        store.select(chosen)
        service.dataTime = clock.instant().toString()
        repository.refresh()
        fun batteryCalls() = service.calls.count { it.startsWith("batteries") }
        val watch = launch { repository.watchForNewReading(10_000) }

        advanceTimeBy(5.minutes - 1.milliseconds)
        runCurrent()
        assertEquals("Not due yet", 1, liveCalls())
        advanceTimeBy(20.seconds)
        runCurrent()
        assertEquals("Due, but not there yet", 3, liveCalls())
        assertEquals(1, batteryCalls())
        assertFalse(repository.status.value.refreshing)

        service.dataTime = clock.instant().toString()
        advanceTimeBy(10.seconds)
        runCurrent()
        assertEquals(2, batteryCalls())
        assertEquals(Instant.parse(service.dataTime).toEpochMilli(), store.snapshot.first()?.measuredAtMillis)

        service.calls.clear()
        advanceTimeBy(60.minutes)
        runCurrent()
        assertTrue("An inverter that went silent is not asked forever", liveCalls() in 1..19)
        watch.cancel()
    }

    @Test
    fun `looking for a new reading stops after an error until the next full refresh`() = test {
        store.select(chosen)
        service.dataTime = clock.instant().toString()
        repository.refresh()
        service.calls.clear()
        service.liveCode = 10402
        val watch = launch { repository.watchForNewReading(10_000) }

        advanceTimeBy(9.minutes)
        runCurrent()

        assertEquals("One check with its one retry", 2, liveCalls())
        assertEquals(1, service.calls.count { it == "token" })
        assertNotNull(repository.status.value.error)
        watch.cancel()
    }

    @Test
    fun `a refresh the owner asks for waits for a quiet check instead of being dropped`() = test {
        store.select(chosen)
        service.dataTime = clock.instant().toString()
        repository.refresh()
        service.calls.clear()
        val gate = CompletableDeferred<Unit>()
        service.beforeLive = { gate.await() }
        val watch = launch { repository.watchForNewReading(10_000) }
        advanceTimeBy(5.minutes)
        runCurrent()
        assertEquals(1, liveCalls())
        assertFalse(repository.status.value.refreshing)

        val tapped = launch { repository.refresh() }
        runCurrent()
        assertTrue(repository.status.value.refreshing)
        gate.complete(Unit)
        tapped.join()

        assertEquals(listOf("live $FAKE_SN", "live $FAKE_SN", "batteries $FAKE_SN"), service.calls.take(3))
        assertFalse(repository.status.value.refreshing)
        watch.cancel()
    }

    @Test
    fun `automatic refresh respects the pause and continues after it`() = test {
        store.select(chosen)
        service.liveCode = 10406
        val auto = launch { repository.autoRefresh() }
        runCurrent()
        advanceTimeBy(15.minutes - 1.milliseconds)
        runCurrent()
        assertEquals(1, liveCalls())

        service.liveCode = 10000
        advanceTimeBy(5.minutes)
        runCurrent()
        assertEquals(2, liveCalls())
        auto.cancel()
    }

    @Test
    fun `automatic refresh continues within five minutes after the phone clock moves back`() = test {
        val auto = launch { repository.autoRefresh() }
        runCurrent()

        clock.moved = -(1.days)
        advanceTimeBy(5.minutes)
        runCurrent()

        val calls = liveCalls()
        auto.cancel()
        assertEquals(2, calls)
    }

    @Test
    fun `automatic refresh waits, instead of looping, while a choice is being saved`() = test {
        val saving = CompletableDeferred<Unit>()
        val slowStore = object : LiveStore by store {
            override suspend fun select(selection: Selection) {
                saving.await()
                store.select(selection)
            }
        }
        val repository = LiveRepository(solax, slowStore, audit, clock)
        store.select(chosen)
        repository.refresh()
        advanceTimeBy(5.minutes)
        launch { repository.select(other) }
        runCurrent()

        // On the main thread, an endless loop here would freeze the app, because the save could never finish.
        clock.readingsLeft = 1_000
        val auto = launch { repository.autoRefresh() }
        runCurrent()
        saving.complete(Unit)
        runCurrent()

        assertEquals(other, store.selection.first())
        assertNotNull(store.snapshot.first())
        auto.cancel()
    }

    // Helpers

    private fun test(block: suspend TestScope.() -> Unit) = scope.runTest {
        credentials.save(
            Credentials("https://fake.invalid", FAKE_CLIENT_ID, FAKE_SECRET),
            Token(FAKE_TOKEN, now() + 10.days.inWholeMilliseconds),
        )
        block()
    }

    private fun now() = clock.millis()

    private fun liveCalls() = service.calls.count { it.startsWith("live") }

    private class FakeService : SolaxService {
        val calls = mutableListOf<String>()
        var liveCode = 10000
        var dataTime: String? = null
        var beforeInverters: suspend () -> Unit = {}
        var beforeLive: suspend () -> Unit = {}

        override suspend fun token(url: String, clientId: String, clientSecret: String, grantType: String): Envelope<TokenDto> {
            calls += "token"
            return Envelope(0, TokenDto(FAKE_TOKEN, THIRTY_DAYS_SECONDS))
        }

        override suspend fun plants(
            url: String,
            authorization: String,
            businessType: Int,
            page: Int?,
            plantId: String?,
        ): Envelope<PageDto<PlantDto>> {
            calls += "plants"
            return Envelope(10000, PageDto(listOf(PlantDto("1", FAKE_PLANT))))
        }

        override suspend fun plantTotals(
            url: String,
            authorization: String,
            plantId: String,
            businessType: Int,
        ): Envelope<PlantTotalsDto> {
            calls += "totals"
            return Envelope(10000, PlantTotalsDto())
        }

        override suspend fun inverters(
            url: String,
            authorization: String,
            plantId: String,
            businessType: Int,
            deviceType: Int,
            page: Int?,
        ): Envelope<PageDto<InverterDto>> {
            calls += "inverters"
            beforeInverters()
            return Envelope(10000, PageDto(listOf(InverterDto(FAKE_SN, FAKE_MODEL))))
        }

        override suspend fun inverterLive(
            url: String,
            authorization: String,
            inverterSn: String,
            businessType: Int,
            deviceType: Int,
        ): Envelope<List<InverterLiveDto>> {
            calls += "live $inverterSn"
            beforeLive()
            return if (liveCode == 10000) Envelope(liveCode, listOf(InverterLiveDto(107, dataTime, eps1 = 450.0))) else Envelope(liveCode)
        }

        override suspend fun batteriesLive(
            url: String,
            authorization: String,
            inverterSn: String,
            businessType: Int,
            deviceType: Int,
            requestSnType: Int,
        ): Envelope<List<BatteryLiveDto>> {
            calls += "batteries $inverterSn"
            return Envelope(10000, listOf(BatteryLiveDto(batterySoc = 80.0, chargeDischargePower = 700.0)))
        }

        // The history requests themselves are tested in HistoryRepositoryTest.

        override suspend fun inverterHistory(
            url: String,
            authorization: String,
            inverterSn: String,
            startMillis: Long,
            endMillis: Long,
            minutes: Int,
            businessType: Int,
            deviceType: Int,
        ): Envelope<List<InverterLiveDto>> {
            calls += "inverter history"
            return Envelope(10000, emptyList())
        }

        override suspend fun batteryHistory(
            url: String,
            authorization: String,
            inverterSn: String,
            startMillis: Long,
            endMillis: Long,
            minutes: Int,
            businessType: Int,
            deviceType: Int,
            requestSnType: Int,
        ): Envelope<List<BatteryLiveDto>> {
            calls += "battery history"
            return Envelope(10000, emptyList())
        }

        override suspend fun energyStats(
            url: String,
            authorization: String,
            request: EnergyStatsRequest,
        ): Envelope<EnergyStatsDto> {
            calls += "stats"
            return Envelope(10000, EnergyStatsDto())
        }
    }
}
