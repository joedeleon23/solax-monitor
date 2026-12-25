package com.solaxmonitor.app.data.live

import com.solaxmonitor.app.data.ChargeSource
import com.solaxmonitor.app.data.DisplaySettings
import com.solaxmonitor.app.data.Priority
import com.solaxmonitor.app.data.live.FlowPath.BatteryToGrid
import com.solaxmonitor.app.data.live.FlowPath.BatteryToHome
import com.solaxmonitor.app.data.live.FlowPath.GridToBattery
import com.solaxmonitor.app.data.live.FlowPath.GridToHome
import com.solaxmonitor.app.data.live.FlowPath.SolarToBattery
import com.solaxmonitor.app.data.live.FlowPath.SolarToGrid
import com.solaxmonitor.app.data.live.FlowPath.SolarToHome
import com.solaxmonitor.app.data.parseDisplaySettings
import com.solaxmonitor.app.ui.dashboard.crossingSeconds
import com.solaxmonitor.app.ui.dashboard.source
import com.solaxmonitor.app.ui.dashboard.target
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Grid: positive is export. Battery: positive is charging. All numbers are invented. */
class EnergyFlowsTest {
    @Test
    fun `sun off-grid feeds the home and charges the battery with the rest`() =
        assertFlows(mapOf(SolarToHome to 97.0, SolarToBattery to 52.0), pv = 149.0, home = 97.0, battery = 52.0, offGrid = true)

    @Test
    fun `at night the battery feeds the home, without its losses`() =
        assertFlows(mapOf(BatteryToHome to 300.0), pv = 0.0, home = 300.0, battery = -340.0, offGrid = true)

    @Test
    fun `a little sun is helped by the battery`() =
        assertFlows(mapOf(SolarToHome to 4_880.0, BatteryToHome to 290.0), pv = 4_880.0, home = 5_170.0, battery = -370.0)

    @Test
    fun `more sun than needed is exported`() = assertFlows(
        mapOf(SolarToHome to 500.0, SolarToBattery to 1_000.0, SolarToGrid to 1_400.0),
        pv = 3_000.0, home = 500.0, battery = 1_000.0, grid = 1_400.0,
    )

    @Test
    fun `the grid helps the home and charges the battery`() {
        assertFlows(mapOf(GridToHome to 400.0), home = 400.0, grid = -400.0)
        assertFlows(mapOf(GridToHome to 400.0, GridToBattery to 1_000.0), home = 400.0, battery = 1_000.0, grid = -1_500.0)
        assertFlows(
            mapOf(SolarToHome to 200.0, BatteryToHome to 300.0, GridToHome to 500.0),
            pv = 200.0, home = 1_000.0, battery = -300.0, grid = -500.0,
        )
    }

    @Test
    fun `a scheduled discharge can reach the grid`() =
        assertFlows(mapOf(BatteryToHome to 400.0, BatteryToGrid to 1_500.0), home = 400.0, battery = -2_000.0, grid = 1_500.0)

    @Test
    fun `battery first gives the sun to the battery and the grid to the home`() {
        assertFlows(
            mapOf(SolarToHome to 1_000.0, GridToBattery to 1_000.0),
            pv = 1_000.0, home = 1_000.0, battery = 1_000.0, grid = -1_000.0,
        )
        assertFlows(
            mapOf(SolarToBattery to 1_000.0, GridToHome to 1_000.0),
            pv = 1_000.0, home = 1_000.0, battery = 1_000.0, grid = -1_000.0, batteryFirst = true,
        )
        assertTrue(DisplaySettings(priority = Priority.BatteryFirst).batteryFirst)
        assertTrue(DisplaySettings(chargeSource = ChargeSource.PvOnly).batteryFirst)
        assertFalse(DisplaySettings(priority = Priority.LoadFirst, chargeSource = ChargeSource.PvThenGrid).batteryFirst)
        assertFalse(DisplaySettings().batteryFirst)
    }

    @Test
    fun `noise, missing values and off-grid grid values draw nothing`() {
        assertFlows(emptyMap(), pv = 9.0, home = 9.0)
        assertFlows(emptyMap(), pv = null, home = null, battery = null, grid = null)
        assertFlows(emptyMap(), home = 300.0, grid = -300.0, offGrid = true)
    }

    @Test
    fun `no path means no power only if every value is there`() {
        fun reading(mode: OperatingMode, home: Double?, grid: Double?) =
            LiveSnapshot(mode, 0.0, home, grid, 0.0, null, null, null, null, 0)
        assertTrue(canSplit(reading(OperatingMode.Normal, 0.0, 0.0)))
        assertTrue(canSplit(reading(OperatingMode.OffGrid, 0.0, null)))
        assertFalse(canSplit(reading(OperatingMode.Normal, 0.0, null)))
        assertFalse(canSplit(reading(OperatingMode.Unknown, null, -500.0)))
    }

    @Test
    fun `saved settings are read back, and damaged ones cannot speed up the checks`() {
        val own = DisplaySettings(false, 30, WorkMode.SelfUse, Priority.LoadFirst, ChargeSource.PvThenGrid, 15)
        assertEquals(own, parseDisplaySettings(Json.encodeToString(own)))
        for (seconds in listOf(0, -5, 1)) {
            assertEquals(DisplaySettings(backToGridPercent = 15), parseDisplaySettings("""{"checkSeconds":$seconds,"backToGridPercent":15}"""))
        }
        for (damaged in listOf(null, "", "{", """{"priority":"Other"}""")) assertEquals(DisplaySettings(), parseDisplaySettings(damaged))
    }

    @Test
    fun `every path has two different ends, and more power is faster`() {
        for (path in FlowPath.entries) assertEquals(path.name, "${path.source}To${path.target}")
        assertEquals(4f, crossingSeconds(0.0))
        assertTrue(crossingSeconds(2_000.0) < crossingSeconds(200.0))
        assertEquals(1.2f, crossingSeconds(50_000.0), 1e-4f)
    }

    private fun assertFlows(
        expected: Map<FlowPath, Double>,
        pv: Double? = 0.0,
        home: Double? = 0.0,
        battery: Double? = 0.0,
        grid: Double? = 0.0,
        offGrid: Boolean = false,
        batteryFirst: Boolean = false,
    ) {
        val mode = if (offGrid) OperatingMode.OffGrid else OperatingMode.Normal
        val reading = LiveSnapshot(mode, pv, home, grid, battery, null, null, null, null, 0)
        assertEquals(expected, energyFlows(reading, batteryFirst))
    }
}
