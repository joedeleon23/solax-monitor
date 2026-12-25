package com.solaxmonitor.app.data.live

import com.solaxmonitor.app.data.api.BatteryLiveDto
import com.solaxmonitor.app.data.api.InverterLiveDto
import com.solaxmonitor.app.data.history.PowerPoint
import com.solaxmonitor.app.data.history.loadKwh
import com.solaxmonitor.app.ui.EnergyUnit
import com.solaxmonitor.app.ui.FormattedValue
import com.solaxmonitor.app.ui.dashboard.pvShare
import com.solaxmonitor.app.ui.formatMeasured
import com.solaxmonitor.app.ui.hasPower
import java.util.Locale
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The values behind the detail screens. All numbers are invented. */
class LiveDetailsTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `PV inputs keep their number, voltage, current and power, also at 0`() {
        val inverter = InverterLiveDto(
            mpptMap = mapOf(
                "MPPT10Power" to 10.0, "MPPT2Voltage" to 350.0, "MPPT2Current" to 0.5, "MPPT2Power" to 175.0,
                "mppt1Voltage" to 300.0, "MPPT3Voltage" to 0.0, "MPPT3Current" to 0.0, "MPPT3Power" to 0.0, "MPPT4Power" to null,
            ),
        )

        assertEquals(
            listOf(
                PowerLine(1, 300.0, null, null), PowerLine(2, 350.0, 0.5, 175.0),
                PowerLine(3, 0.0, 0.0, 0.0), PowerLine(10, null, null, 10.0),
            ),
            details(inverter).pvInputs,
        )
    }

    @Test
    fun `AC and EPS phases are read in both spellings, without the silent ones`() {
        val live = """{"acVoltage1":230.1,"acCurrent1":1.5,"acPower1":300,"acVoltage2":null,"gridFrequency":null,"acFrequency1":60,
            "EPSL1Voltage":219.9,"EPSL1Current":1.4,"EPSL1ActivePower":328,"inverterTemperature":40.4}"""
        val documented = """{"epsl1Voltage":219.9,"epsl1Current":1.4,"epsl1ActivePower":328}"""
        val details = details(json.decodeFromString<InverterLiveDto>(live))

        assertEquals(listOf(PowerLine(1, 230.1, 1.5, 300.0)), details.ac)
        assertEquals(listOf(PowerLine(1, 219.9, 1.4, 328.0)), details.eps)
        assertEquals(details.eps, details(json.decodeFromString<InverterLiveDto>(documented)).eps)
        assertEquals(60.0, details.gridHertz)
        assertEquals(40.4, details.inverterCelsius)
    }

    @Test
    fun `EPS power without voltage and current stays, with the missing values as null`() {
        assertEquals(listOf(PowerLine(1, null, null, 328.0)), details(InverterLiveDto(107, eps1 = 328.0)).eps)
    }

    @Test
    fun `every battery keeps its own values`() {
        val battery = """{"batteryVoltage":52.5,"batteryCurrent":-3.5,"batteryTemperature":32,"batterySOH":99,
            "batteryCycleTimes":120,"batteryRemainings":16}"""
        val read = json.decodeFromString<BatteryLiveDto>(battery)

        assertEquals(
            listOf(BatteryDetails(52.5, -3.5, 32.0, 16.0, 99.0, 120.0)),
            liveDetails(InverterLiveDto(), listOf(read, BatteryLiveDto(batterySoc = 50.0)), null, null).batteries,
        )
    }

    @Test
    fun `the work mode is known only when the status names it`() {
        assertEquals(WorkMode.SelfUse, workMode(150))
        assertEquals(WorkMode.SelfUse, workMode(174))
        assertEquals(WorkMode.FeedInPriority, workMode(153))
        assertEquals(WorkMode.BackUp, workMode(152))
        assertEquals(WorkMode.TimeOfUse, workMode(133))
        for (status in listOf(null, 102, 103, 107, 136, 139, 160, 176)) assertNull("Status $status", workMode(status))
    }

    @Test
    fun `PV share needs a size and stays between 0 and 1`() {
        assertEquals(0.25f, pvShare(reading(1_000.0, 4.0)))
        assertEquals(1f, pvShare(reading(5_000.0, 4.0)))
        for (capacity in listOf(null, 0.0)) assertNull(pvShare(reading(1_000.0, capacity)))
        assertNull(pvShare(reading(null, 4.0)))
    }

    @Test
    fun `home energy adds up 15-minute points and is unknown without any`() {
        assertEquals(1.0, loadKwh(List(8) { point(it, 500.0) })!!, 1e-9)
        assertEquals(0.5, loadKwh(List(4) { point(it, 500.0) } + point(5, null))!!, 1e-9)
        assertNull(loadKwh(listOf(point(0, null))))
        assertNull(loadKwh(emptyList()))
    }

    @Test
    fun `measured values have one decimal, and rounding to 0 W means no flow`() {
        assertEquals(FormattedValue("355.3", EnergyUnit.Volts), formatMeasured(355.26, EnergyUnit.Volts, Locale.US))
        assertEquals(FormattedValue("0.0", EnergyUnit.Amps), formatMeasured(0.0, EnergyUnit.Amps, Locale.US))
        assertTrue(hasPower(-1.0))
        for (watts in listOf(null, 0.0, 0.4, -0.4)) assertFalse("$watts", hasPower(watts))
    }

    private fun details(inverter: InverterLiveDto) = liveDetails(inverter, emptyList(), null, null)

    private fun point(index: Int, load: Double?) = PowerPoint(index * 15, null, load, null, null, null)

    private fun reading(pv: Double?, capacity: Double?) =
        LiveSnapshot(OperatingMode.OffGrid, pv, null, null, null, null, null, null, null, 0, details = LiveDetails(pvCapacityKwp = capacity))
}
