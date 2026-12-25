package com.solaxmonitor.app.ui

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FormatTest {
    private fun power(watts: Double, locale: Locale = Locale.US) = formatPower(watts, locale)

    @Test
    fun `power switches to kilowatts at 1000 W and never shows a sign`() {
        assertEquals(FormattedValue("0", EnergyUnit.Watts), power(0.0))
        assertEquals(FormattedValue("999", EnergyUnit.Watts), power(999.4))
        assertEquals(FormattedValue("1.00", EnergyUnit.Kilowatts), power(999.6))
        assertEquals(FormattedValue("512", EnergyUnit.Watts), power(-512.0))
        assertEquals(FormattedValue("3.25", EnergyUnit.Kilowatts), power(-3250.0))
        assertEquals(FormattedValue("3,25", EnergyUnit.Kilowatts), power(3250.0, Locale.GERMANY))
    }

    @Test
    fun `directions follow the SolaX signs`() {
        assertEquals(BatteryDirection.Charging, batteryDirection(512.0))
        assertEquals(BatteryDirection.Discharging, batteryDirection(-512.0))
        assertEquals(BatteryDirection.Idle, batteryDirection(-0.4))
        assertEquals(GridDirection.Export, gridDirection(512.0))
        assertEquals(GridDirection.Import, gridDirection(-512.0))
        assertEquals(GridDirection.NoFlow, gridDirection(0.4))
    }

    @Test
    fun `a reading is old after more than 20 minutes`() {
        assertFalse(isOldReading(0, OLD_AFTER_MILLIS))
        assertTrue(isOldReading(0, OLD_AFTER_MILLIS + 1))
        assertFalse(isOldReading(null, OLD_AFTER_MILLIS * 9))
    }
}
