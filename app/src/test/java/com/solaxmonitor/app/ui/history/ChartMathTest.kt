package com.solaxmonitor.app.ui.history

import com.solaxmonitor.app.data.history.EnergyBar
import com.solaxmonitor.app.data.history.PowerPoint
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChartMathTest {
    private fun point(minute: Int, pv: Double?) = PowerPoint(minute, pv, null, null, null, null)
    private fun bar(period: Int, pv: Double?) = EnergyBar(period, pv, null, null, null, null, null)
    private val today = LocalDate.of(2026, 12, 24)

    @Test
    fun `lines break at missing values and long gaps, never at zero`() {
        val points = listOf(
            point(0, 1.0), point(15, 0.0), point(30, null), point(45, 2.0), point(75, 3.0), point(120, 4.0),
        )
        val minutes = lineSegments(points) { it.pvWatts }.map { segment -> segment.map { it.minuteOfDay } }
        assertEquals(listOf(listOf(0, 15), listOf(45, 75), listOf(120)), minutes)
        assertTrue(lineSegments(emptyList()) { it.pvWatts }.isEmpty())
    }

    @Test
    fun `axis covers every value and zero, in even steps`() {
        for (values in listOf(listOf(0.0), listOf(-900.0, -20.0), listOf(-1_250.0, 3_480.0), listOf(4_999.0), emptyList())) {
            val ticks = axisTicks(values, minSpan = 100.0)
            assertTrue("$values gives $ticks", ticks.size in 2..10)
            assertTrue("$values gives $ticks", ticks.any { it == 0.0 })
            assertTrue("$values gives $ticks", values.all { it >= ticks.first() && it <= ticks.last() })
            val steps = ticks.zipWithNext { a, b -> b - a }
            assertTrue("$values gives $ticks", steps.all { it > 0 && kotlin.math.abs(it - steps[0]) < 1e-6 })
        }
    }

    @Test
    fun `periods never go into the future`() {
        assertEquals(today, shiftPeriod(PeriodType.Day, today, 1, today))
        assertEquals(LocalDate.of(2026, 12, 23), shiftPeriod(PeriodType.Day, today, -1, today))
        val november = shiftPeriod(PeriodType.Month, today, -1, today)
        assertEquals(11, november.monthValue)
        assertFalse(isCurrentPeriod(PeriodType.Month, november, today))
        assertTrue(isCurrentPeriod(PeriodType.Month, shiftPeriod(PeriodType.Month, november, 5, today), today))
        assertEquals(2025, shiftPeriod(PeriodType.Year, today, -1, today).year)
    }

    @Test
    fun `days and months that have not started are left out`() {
        val days = (1..31).map { bar(it, 0.0) }
        assertEquals(24, startedBars(days, PeriodType.Month, today, today).size)
        assertEquals(31, startedBars(days, PeriodType.Month, LocalDate.of(2026, 10, 1), today).size)
        assertEquals(28, barSlots(PeriodType.Month, LocalDate.of(2026, 2, 1)))
    }

    @Test
    fun `totals and peaks tell missing from zero`() {
        assertNull(total(listOf(bar(1, null))) { it.pvKwh })
        assertEquals(0.0, total(listOf(bar(1, 0.0), bar(2, null))) { it.pvKwh }!!, 0.0)
        assertEquals(5.0, total(listOf(bar(1, 2.0), bar(2, 3.0))) { it.pvKwh }!!, 0.0)
        assertTrue(peaks(listOf(bar(1, null))) { it.pvKwh }.isEmpty())
        assertEquals(listOf(2), peaks(listOf(bar(1, 1.0), bar(2, 3.0), bar(3, null))) { it.pvKwh }.map { it.period })
    }

    @Test
    fun `touch picks the nearest value`() {
        assertEquals(30, nearestPoint(listOf(point(0, 1.0), point(30, 1.0)), 20)?.minuteOfDay)
        assertNull(nearestPoint(emptyList(), 20))
        assertEquals(3, nearestBar(listOf(bar(1, 1.0), bar(3, 1.0)), 9)?.period)
    }
}
