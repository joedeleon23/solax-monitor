package com.solaxmonitor.app.data.history

import com.solaxmonitor.app.data.api.BatteryLiveDto
import com.solaxmonitor.app.data.api.InverterLiveDto
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

/** From history rows to the points of the day chart. All numbers are invented. */
class PowerPointsTest {
    private val date = LocalDate.of(2026, 12, 24)

    @Test
    fun `inverter and battery are joined on the plant minute, not the second`() {
        val points = points(
            listOf(offGrid("2026-12-24 18:35:02", 450.0), offGrid("2026-12-24 18:50:02", 460.0)),
            battery("2026-12-24 18:35:48", 80.0, -700.0),
            battery("2026-12-24 18:51:00", 10.0, 1.0),
            battery("2026-12-23 18:50:02", 20.0, 2.0),
            battery(null, 30.0, 3.0),
        )

        assertEquals(
            listOf(
                PowerPoint(18 * 60 + 35, 100.0, 450.0, 0.0, -700.0, 80.0),
                PowerPoint(18 * 60 + 50, 100.0, 460.0, 0.0, null, null),
            ),
            points,
        )
    }

    @Test
    fun `several batteries give the net power and the average charge`() {
        val point = points(
            listOf(offGrid("2026-12-24 08:00:00")),
            battery("2026-12-24 08:00:00", 80.0, 700.0),
            battery("2026-12-24 08:00:30", 60.0, -200.0),
        ).single()

        assertEquals(500.0 to 70.0, point.batteryWatts to point.batteryPercent)
    }

    @Test
    fun `on-grid load without a total is phase 1 minus grid power`() {
        val importing = InverterLiveDto(102, plantLocalTime = "2026-12-24 08:00:00", ac1 = 500.0, gridPower = -200.0)
        val exporting = importing.copy(plantLocalTime = "2026-12-24 08:15:00", gridPower = 300.0)

        assertEquals(
            listOf(PowerPoint(480, null, 700.0, -200.0, null, null), PowerPoint(495, null, 200.0, 300.0, null, null)),
            points(listOf(importing, exporting)),
        )
    }

    @Test
    fun `points are in order, once per minute, from midnight to the end of the day`() {
        val points = points(
            listOf(
                offGrid("2026-12-24 23:59:59"),
                offGrid("2026-12-24 08:00:00", 1.0),
                offGrid("2026-12-24 08:00:30", 2.0),
                offGrid("2026-12-24 00:00:00"),
            ),
        )

        assertEquals(listOf(0, 480, 1_439), points.map { it.minuteOfDay })
        assertEquals(1.0, points[1].loadWatts)
    }

    @Test
    fun `rows from another date and rows without a readable time are dropped`() {
        val times = listOf(
            "2026-12-23 23:59:59", "2026-12-25 00:00:00", "2025-12-24 08:00:00",
            null, "", "yesterday", "2026-12-24", "2026-12-24 ", "2026-12-24 08", "2026-12-24 xx:00:00",
            "2026-12-24 08:xx:00", "2026-12-24T08:00:00", "24.12.2026 08:00",
        )

        for (time in times) assertEquals("Time $time", emptyList<PowerPoint>(), points(listOf(offGrid(time))))
    }

    @Test
    fun `times that do not exist are dropped`() {
        for (time in listOf("24:00:00", "25:10:00", "08:60:00", "-1:30:00")) {
            assertEquals("Time $time", emptyList<PowerPoint>(), points(listOf(offGrid("2026-12-24 $time"))))
        }
    }

    @Test
    fun `missing values stay null and never become 0`() {
        val time = "2026-12-24 08:00:00"
        val empty = listOf(PowerPoint(480, null, null, null, null, null))

        assertEquals(empty, points(listOf(InverterLiveDto(plantLocalTime = time)), BatteryLiveDto(plantLocalTime = time)))
        assertEquals(empty, points(listOf(InverterLiveDto(107, plantLocalTime = time))))
        assertEquals(emptyList<PowerPoint>(), points(emptyList(), battery(time, 80.0, 700.0)))
    }

    private fun points(inverter: List<InverterLiveDto>, vararg battery: BatteryLiveDto) =
        powerPoints(date, inverter, battery.toList())

    private fun offGrid(time: String?, load: Double = 450.0) =
        InverterLiveDto(107, plantLocalTime = time, pvTotal = 100.0, gridPower = 0.0, eps1 = load)

    private fun battery(time: String?, percent: Double, watts: Double) = BatteryLiveDto(time, percent, watts)
}
