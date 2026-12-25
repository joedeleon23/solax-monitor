package com.solaxmonitor.app.data

import com.solaxmonitor.app.data.api.BATTERY
import com.solaxmonitor.app.data.api.DEVICES_PATH
import com.solaxmonitor.app.data.api.DEVICE_HISTORY_PATH
import com.solaxmonitor.app.data.api.DEVICE_LIVE_PATH
import com.solaxmonitor.app.data.api.ENERGY_STATS_PATH
import com.solaxmonitor.app.data.api.INVERTER
import com.solaxmonitor.app.data.api.PLANTS_PATH
import com.solaxmonitor.app.data.api.PLANT_TOTALS_PATH
import com.solaxmonitor.app.data.api.TOKEN_PATH
import com.solaxmonitor.app.data.audit.AuditDao
import com.solaxmonitor.app.data.audit.AuditEntry
import com.solaxmonitor.app.data.credentials.CredentialStore
import com.solaxmonitor.app.data.credentials.Credentials
import com.solaxmonitor.app.data.credentials.Token
import com.solaxmonitor.app.data.live.LiveSnapshot
import com.solaxmonitor.app.data.live.LiveStore
import com.solaxmonitor.app.data.live.Selection
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest

// Invented values only.
const val FAKE_CLIENT_ID = "FAKE-CLIENT-ID"
const val FAKE_SECRET = "FAKE-CLIENT-SECRET"
const val FAKE_TOKEN = "FAKE-ACCESS-TOKEN"
const val FAKE_PLANT = "FAKE-PLANT-NAME"
const val FAKE_SN = "FAKE-INVERTER-SN"
const val FAKE_BATTERY_SN = "FAKE-BATTERY-SN"
const val FAKE_MODEL = "FAKE-MODEL"
const val THIRTY_DAYS_SECONDS = 2_591_999L
val NOW: Instant = Instant.parse("2026-01-02T03:04:05Z")

/** A local stand-in for SolaX. Replies can be replaced per test, and requests are kept per endpoint. */
class FakeSolax : AutoCloseable {
    val tokenCalls = CopyOnWriteArrayList<RecordedRequest>()
    val plantCalls = CopyOnWriteArrayList<RecordedRequest>()

    @Volatile var onToken: (RecordedRequest) -> MockResponse = { tokenReply() }

    @Volatile var onPlants: (RecordedRequest) -> MockResponse = { plantsReply() }

    val deviceCalls = CopyOnWriteArrayList<RecordedRequest>()
    val inverterLiveCalls = CopyOnWriteArrayList<RecordedRequest>()
    val batteryLiveCalls = CopyOnWriteArrayList<RecordedRequest>()

    @Volatile var onDevices: (RecordedRequest) -> MockResponse = { devicesReply() }

    @Volatile var onInverterLive: (RecordedRequest) -> MockResponse = { liveReply(inverterJson()) }

    @Volatile var onBatteriesLive: (RecordedRequest) -> MockResponse = { liveReply(batteryJson()) }

    val inverterHistoryCalls = CopyOnWriteArrayList<RecordedRequest>()
    val batteryHistoryCalls = CopyOnWriteArrayList<RecordedRequest>()
    val statsCalls = CopyOnWriteArrayList<RecordedRequest>()

    val totalsCalls = CopyOnWriteArrayList<RecordedRequest>()

    @Volatile var onTotals: (RecordedRequest) -> MockResponse = { totalsReply() }

    @Volatile var onInverterHistory: (RecordedRequest) -> MockResponse = { liveReply() }

    @Volatile var onBatteryHistory: (RecordedRequest) -> MockResponse = { liveReply() }

    @Volatile var onStats: (RecordedRequest) -> MockResponse = { statsReply() }

    private val server = MockWebServer()
    val baseUrl: String

    init {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.url.encodedPath) {
                TOKEN_PATH -> onToken(request.also { tokenCalls += it })
                PLANTS_PATH -> onPlants(request.also { plantCalls += it })
                PLANT_TOTALS_PATH -> onTotals(request.also { totalsCalls += it })
                DEVICES_PATH -> onDevices(request.also { deviceCalls += it })
                DEVICE_LIVE_PATH -> when (request.url.queryParameter("deviceType")) {
                    INVERTER.toString() -> onInverterLive(request.also { inverterLiveCalls += it })
                    BATTERY.toString() -> onBatteriesLive(request.also { batteryLiveCalls += it })
                    else -> http(400)
                }
                DEVICE_HISTORY_PATH -> when (request.url.queryParameter("deviceType")) {
                    INVERTER.toString() -> onInverterHistory(request.also { inverterHistoryCalls += it })
                    BATTERY.toString() -> onBatteryHistory(request.also { batteryHistoryCalls += it })
                    else -> http(400)
                }
                ENERGY_STATS_PATH -> onStats(request.also { statsCalls += it })
                else -> http(404)
            }
        }
        server.start()
        baseUrl = server.url("/").toString().removeSuffix("/")
    }

    override fun close() = server.close()
}

fun http(status: Int, body: String = ""): MockResponse = MockResponse.Builder().code(status).body(body).build()

/** Failure as seen live: HTTP 200 with a null result. The message carries secrets, to prove it is never kept. */
fun failure(code: Int): MockResponse =
    http(200, """{"code":$code,"message":"$FAKE_SECRET $FAKE_TOKEN $FAKE_PLANT","result":null}""")

/** token_type is "Bearer" here because the live API does that. */
fun tokenJson(token: String = FAKE_TOKEN) =
    """{"code":0,"message":"$FAKE_SECRET","result":{"access_token":"$token","token_type":"Bearer",""" +
        """"expires_in":$THIRTY_DAYS_SECONDS,"scope":"all"}}"""

fun tokenReply(token: String = FAKE_TOKEN): MockResponse = http(200, tokenJson(token))

fun plantsReply(ids: List<String> = listOf("1"), pages: Int = 1, name: (String) -> String = { FAKE_PLANT }): MockResponse = pageReply(
    ids.map { """{"plantId":"$it","plantName":"${name(it)}","plantState":null,"pvCapacity":5.5,"loginName":"fake-login"}""" },
    pages,
)

fun totalsReply(): MockResponse = http(
    200,
    """{"code":10000,"message":"$FAKE_TOKEN","result":{"plantId":"1","dailyYield":12,"dailyCharged":5,"dailyDischarged":1.8,
        "dailyImported":0,"dailyExported":null,"totalCharged":500,"totalDischarged":450,"totalImported":70,"totalExported":0}}""",
)

fun devicesReply(serials: List<String> = listOf(FAKE_SN)): MockResponse = pageReply(
    serials.map { """{"deviceSn":"$it","deviceModelName":"$FAKE_MODEL","registerNo":"FAKE-REGISTER","onlineStatus":1}""" },
)

private fun pageReply(records: List<String>, pages: Int = 1) = http(
    200,
    """{"code":10000,"message":"$FAKE_TOKEN","result":{"total":"${records.size * pages}","pages":$pages,"records":[${records.joinToString()}]}}""",
)

fun liveReply(vararg devices: String): MockResponse =
    http(200, """{"code":10000,"message":"$FAKE_TOKEN","result":[${devices.joinToString()}]}""")

fun statsReply(vararg rows: String): MockResponse = http(
    200,
    """{"code":10000,"message":"$FAKE_TOKEN","result":{"plantEnergyStatDataList":[${rows.joinToString()}]}}""",
)

/** The live shape: capital field names, nulls, whole numbers, and fields the app does not read. */
fun inverterJson(status: Int? = 107, totalActivePower: Int? = null, gridPower: Int? = 0): String = """
    {"deviceSn":"$FAKE_SN","registerNo":"FAKE-REGISTER","deviceStatus":$status,
    "plantLocalTime":"2026-01-02 11:04:05","dataTime":"2026-01-02T03:04:05.000+00:00",
    "MPPTTotalInputPower":null,
    "mpptMap":{"MPPT1Power":900,"MPPT1Voltage":310.5,"MPPT1Current":3,
               "MPPT2Power":300.5,"MPPT2Voltage":250,"MPPT2Current":1.2},
    "pvMap":{"PV1Power":900,"PV2Power":300.5},
    "totalActivePower":$totalActivePower,"gridPower":$gridPower,"acPower1":0,"acPower2":null,"acPower3":null,
    "EPSL1ActivePower":450,"EPSL2ActivePower":null,"EPSL3ActivePower":null,
    "dailyYield":12,"totalYield":3456.5,"futureField":{"nested":[1,"x",null]}}
"""

fun batteryJson(percent: Int? = 80, watts: Int? = 700): String =
    """{"deviceSn":"$FAKE_BATTERY_SN","deviceStatus":1,"batterySOC":$percent,"chargeDischargePower":$watts,"batterySOH":null}"""

/** Same rules as DataStoreLiveStore: a new choice drops the reading, and a reading for another choice is ignored. */
class FakeLiveStore : LiveStore {
    private val saved = MutableStateFlow<Pair<Selection?, LiveSnapshot?>>(null to null)

    override val selection: Flow<Selection?> = saved.map { it.first }.distinctUntilChanged()
    override val snapshot: Flow<LiveSnapshot?> = saved.map { it.second }.distinctUntilChanged()

    override suspend fun select(selection: Selection) {
        saved.value = selection to null
    }

    override suspend fun saveSnapshot(selection: Selection, snapshot: LiveSnapshot) =
        saved.update { if (it.first == selection) it.copy(second = snapshot) else it }

    /** What forgetPlant() does when the credentials are replaced or removed. */
    fun forgetPlant() {
        saved.value = null to null
    }
}

class FakeCredentialStore : CredentialStore {
    private val saved = MutableStateFlow<Pair<Credentials?, Token?>>(null to null)

    override val hasCredentials: Flow<Boolean> = saved.map { it.first != null }
    override val keptFromEarlierInstall = MutableStateFlow(false)

    override suspend fun useKept() {
        keptFromEarlierInstall.value = false
    }

    override suspend fun credentials(): Credentials? = saved.value.first
    override suspend fun token(): Token? = saved.value.second

    override suspend fun save(credentials: Credentials, token: Token) {
        saved.value = credentials to token
    }

    override suspend fun saveToken(token: Token) = saved.update { if (it.first == null) it else it.copy(second = token) }

    override suspend fun clear() {
        saved.value = null to null
    }
}

/** Behaves like the SQL in AuditDao: ids go up, newest first, and trim keeps the highest ids. */
class FakeAuditDao : AuditDao {
    private val nextId = AtomicLong(1)
    private val rows = MutableStateFlow<List<AuditEntry>>(emptyList())

    override fun entries(): Flow<List<AuditEntry>> = rows.map { list -> list.sortedByDescending { it.id } }

    override suspend fun insert(entry: AuditEntry) {
        val row = entry.copy(id = nextId.getAndIncrement())
        rows.update { it + row }
    }

    override suspend fun trim(limit: Int) = rows.update { list ->
        val keep = list.map { it.id }.sortedDescending().take(limit).toSet()
        list.filter { it.id in keep }
    }

    override suspend fun deleteAll() {
        rows.value = emptyList()
    }
}
