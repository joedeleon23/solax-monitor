package com.solaxmonitor.app.data.live

import com.solaxmonitor.app.data.NOW
import com.solaxmonitor.app.data.api.BatteryLiveDto
import com.solaxmonitor.app.data.api.InverterLiveDto
import com.solaxmonitor.app.data.batteryJson
import com.solaxmonitor.app.data.inverterJson
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** From SolaX JSON to one reading. All numbers are invented. */
class LiveSnapshotTest {
    private val json = Json { ignoreUnknownKeys = true } // As in createSolaxService.
    private val fetchedAt = NOW.toEpochMilli() + 60_000

    // JSON

    @Test
    fun `the live shape is read completely`() {
        val expected = LiveSnapshot(
            mode = OperatingMode.OffGrid,
            pvWatts = 1_200.5, // Voltages and currents are not added.
            loadWatts = 450.0,
            gridWatts = 0.0,
            batteryWatts = 700.0,
            batteryPercent = 80.0,
            dailyYieldKwh = 12.0,
            totalYieldKwh = 3_456.5,
            measuredAtMillis = NOW.toEpochMilli(),
            fetchedAtMillis = fetchedAt,
            pvInputWatts = listOf(900.0, 300.5),
            acWatts = 450.0,
        )

        // The details have their own test.
        assertEquals(expected, parse(inverterJson(), batteryJson()).copy(details = LiveDetails()))
    }

    @Test
    fun `the documented lowercase names are read too`() {
        val reading = parse(
            """{"deviceStatus":107,"mpptMap":{"mppt1Power":100.5,"mppt1Voltage":300,"mppt12Power":50},
               "epsl1ActivePower":10,"epsl2ActivePower":20.5,"epsl3ActivePower":30}""",
        )

        assertEquals(150.5, reading.pvWatts)
        assertEquals(60.5, reading.loadWatts)
    }

    @Test
    fun `missing and null fields stay null and never become 0`() {
        val nothing = LiveSnapshot(OperatingMode.Unknown, null, null, null, null, null, null, null, null, fetchedAt)

        assertEquals(nothing, parse("{}", "{}"))
        assertEquals(
            nothing.copy(mode = OperatingMode.OffGrid),
            parse(
                """{"deviceStatus":107,"dataTime":null,"MPPTTotalInputPower":null,"mpptMap":{"MPPT1Power":null},
                   "gridPower":null,"EPSL1ActivePower":null,"dailyYield":null,"totalYield":null}""",
                batteryJson(percent = null, watts = null),
            ),
        )
        assertEquals(nothing.copy(mode = OperatingMode.Normal), parse("""{"deviceStatus":102,"mpptMap":null}"""))
    }

    @Test
    fun `the time is read with its offset, and a bad time gives null`() {
        assertEquals(NOW.toEpochMilli(), InverterLiveDto(dataTime = "2026-01-02T11:04:05.000+08:00").read().measuredAtMillis)
        for (bad in listOf("", "yesterday", "2026-01-02 03:04:05", "2026-01-02T03:04:05", "2026-13-02T03:04:05.000+00:00")) {
            assertNull(bad, InverterLiveDto(dataTime = bad).read().measuredAtMillis)
        }
    }

    // Mode

    @Test
    fun `every status belongs to its documented group`() {
        val groups = mapOf(
            OperatingMode.OffGrid to listOf(107, 139),
            OperatingMode.EpsCheck to listOf(106),
            OperatingMode.Normal to
                listOf(102, 160) + (130..138) + (141..147) + (150..155) + (174..177) + (1301..1309),
            OperatingMode.Waiting to listOf(100),
            OperatingMode.SelfCheck to listOf(101, 108),
            OperatingMode.Fault to listOf(103),
            OperatingMode.PermanentFault to listOf(104),
            OperatingMode.Updating to listOf(105),
            OperatingMode.Idle to listOf(109),
            OperatingMode.Standby to listOf(110),
            // Documented but in no group, then codes next to a group, then codes that do not exist.
            OperatingMode.Other to
                listOf(111, 112, 113, 114, 140, 170, 171, 129, 148, 149, 156, 161, 173, 178, 1300, 1310, 0, -1, 9_999),
            OperatingMode.Unknown to listOf(null),
        )

        assertEquals(OperatingMode.entries.toSet(), groups.keys)
        for ((mode, statuses) in groups) for (status in statuses) assertEquals("Status $status", mode, operatingMode(status))
    }

    // Load

    @Test
    fun `off-grid load is the sum of the reported EPS phases`() {
        for (status in listOf(107, 139)) {
            assertEquals(600.0, InverterLiveDto(status, eps1 = 100.0, eps2 = 200.0, eps3 = 300.0).read().loadWatts)
            assertEquals(0.0, InverterLiveDto(status, eps1 = 0.0).read().loadWatts)
            assertNull(InverterLiveDto(status, totalActivePower = 800.0, gridPower = 0.0).read().loadWatts)
        }
    }

    @Test
    fun `on-grid load is AC power minus grid power`() {
        // Export is positive, import is negative.
        assertNormalLoad(500.0, total = 800.0, grid = 300.0)
        assertNormalLoad(1_000.0, total = 800.0, grid = -200.0)
        assertNormalLoad(400.0, total = -600.0, grid = -1_000.0) // Charging the battery from the grid.
        assertNormalLoad(0.0, total = 0.0, grid = 0.0)
    }

    @Test
    fun `on-grid load falls back to the AC phases`() {
        assertEquals(
            500.0,
            InverterLiveDto(102, ac1 = 100.0, ac2 = 200.0, ac3 = 300.0, gridPower = 100.0).read().loadWatts,
        )
        assertEquals(700.0, InverterLiveDto(102, ac1 = 500.0, gridPower = -200.0).read().loadWatts)
        // The total wins when it is there.
        assertEquals(800.0, InverterLiveDto(102, totalActivePower = 800.0, ac1 = 1.0, gridPower = 0.0).read().loadWatts)
    }

    @Test
    fun `on-grid load hides noise, and is unavailable when it cannot be right`() {
        assertNormalLoad(0.0, total = 480.0, grid = 500.0)
        assertNormalLoad(0.0, total = 450.0, grid = 500.0)
        assertNormalLoad(null, total = 449.0, grid = 500.0)
        assertNormalLoad(null, total = null, grid = 500.0)
        assertNormalLoad(null, total = 500.0, grid = null)
        assertNull(InverterLiveDto(102, ac1 = 500.0).read().loadWatts)
    }

    @Test
    fun `load is unavailable in every other mode, even with all inputs`() {
        for (status in listOf(null, 100, 101, 103, 104, 105, 106, 109, 110, 140, 9_999)) {
            val inverter = InverterLiveDto(status, gridPower = 1.0, totalActivePower = 500.0, ac1 = 500.0, eps1 = 500.0)
            assertNull("Status $status", inverter.read().loadWatts)
        }
    }

    // PV and battery

    @Test
    fun `PV uses the total, and adds the MPPT powers only without one`() {
        val strings = mapOf("MPPT1Power" to 100.0, "MPPT2Power" to null, "MPPT3Power" to 50.0, "MPPT1Voltage" to 300.0)

        assertEquals(150.0, InverterLiveDto(mpptMap = strings).read().pvWatts)
        assertEquals(140.0, InverterLiveDto(pvTotal = 140.0, mpptMap = strings).read().pvWatts)
        assertEquals(0.0, InverterLiveDto(pvTotal = 0.0, mpptMap = strings).read().pvWatts)
        assertNull(InverterLiveDto(mpptMap = mapOf("MPPT1Voltage" to 300.0)).read().pvWatts)
        assertNull(InverterLiveDto(mpptMap = emptyMap()).read().pvWatts)
    }

    @Test
    fun `signs are passed on unchanged`() {
        for (watts in listOf(700.0, -700.0)) {
            val reading = InverterLiveDto(102, gridPower = watts).read(battery(50.0, watts))
            assertEquals(watts, reading.gridWatts)
            assertEquals(watts, reading.batteryWatts)
        }
    }

    @Test
    fun `several batteries give the net power and the average charge`() {
        val inverter = InverterLiveDto(107)
        val both = inverter.read(battery(80.0, 700.0), battery(60.0, -200.0))
        val oneSilent = inverter.read(battery(0.0, -300.0), BatteryLiveDto())
        val none = inverter.read()

        assertEquals(500.0 to 70.0, both.batteryWatts to both.batteryPercent)
        assertEquals(-300.0 to 0.0, oneSilent.batteryWatts to oneSilent.batteryPercent)
        assertEquals(null to null, none.batteryWatts to none.batteryPercent)
    }

    @Test
    fun `PV inputs are ordered by number, in either spelling, without the silent ones`() {
        val inputs = mapOf(
            "MPPT10Power" to 10.0, "MPPT2Power" to 2.0, "mppt1Power" to 1.0, "MPPT4Power" to 0.0,
            "MPPT3Power" to null, "MPPT1Voltage" to 300.0,
        )

        assertEquals(listOf(1.0, 2.0, 0.0, 10.0), InverterLiveDto(mpptMap = inputs).read().pvInputWatts)
        assertEquals(emptyList<Double>(), InverterLiveDto(pvTotal = 500.0).read().pvInputWatts)
    }

    // AC output

    @Test
    fun `AC power is the EPS output off-grid and the AC output otherwise`() {
        val all = InverterLiveDto(totalActivePower = 800.0, ac1 = 1.0, eps1 = 100.0, eps2 = 50.0)

        assertEquals(150.0, all.copy(deviceStatus = 107).read().acWatts)
        assertEquals(800.0, all.copy(deviceStatus = 102).read().acWatts)
        assertEquals(500.0, InverterLiveDto(102, ac1 = 300.0, ac2 = 200.0, eps1 = 9.0).read().acWatts)
        assertEquals(-600.0, InverterLiveDto(102, totalActivePower = -600.0).read().acWatts)
        // The output of the wrong side is never used instead.
        assertNull(InverterLiveDto(107, totalActivePower = 800.0, ac1 = 800.0).read().acWatts)
        assertNull(InverterLiveDto(102, eps1 = 100.0).read().acWatts)
    }

    // Storage

    @Test
    fun `a reading saved by the previous app version can still be read`() {
        val old = """{"mode":"OffGrid","pvWatts":1200.5,"loadWatts":450.0,"gridWatts":0.0,"batteryWatts":-700.0,
            "batteryPercent":80.0,"dailyYieldKwh":12.0,"totalYieldKwh":null,"measuredAtMillis":1000,"fetchedAtMillis":2000}"""

        // Json without options, as in DataStoreLiveStore.
        assertEquals(
            LiveSnapshot(OperatingMode.OffGrid, 1_200.5, 450.0, 0.0, -700.0, 80.0, 12.0, null, 1_000, 2_000, emptyList(), null),
            Json.decodeFromString<LiveSnapshot>(old),
        )
    }

    @Test
    fun `a reading is the same after saving and loading`() {
        val reading = parse(inverterJson(), batteryJson())

        assertEquals(reading, Json.decodeFromString<LiveSnapshot>(Json.encodeToString(reading)))
    }

    // Helpers

    private fun battery(percent: Double, watts: Double) = BatteryLiveDto(batterySoc = percent, chargeDischargePower = watts)

    private fun InverterLiveDto.read(vararg batteries: BatteryLiveDto) = liveSnapshot(this, batteries.toList(), fetchedAt)

    private fun parse(inverter: String, vararg batteries: String) = liveSnapshot(
        json.decodeFromString<InverterLiveDto>(inverter),
        batteries.map { json.decodeFromString<BatteryLiveDto>(it) },
        fetchedAt,
    )

    private fun assertNormalLoad(expected: Double?, total: Double?, grid: Double?) = assertEquals(
        "total $total, grid $grid",
        expected,
        InverterLiveDto(deviceStatus = 102, totalActivePower = total, gridPower = grid).read().loadWatts,
    )
}
