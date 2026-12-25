package com.solaxmonitor.app.ui.widget

import com.solaxmonitor.app.ui.EnergyUnit
import com.solaxmonitor.app.ui.FormattedValue
import com.solaxmonitor.app.ui.PvInput
import com.solaxmonitor.app.ui.formatPvInputs
import com.solaxmonitor.app.ui.isInverterInput
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetLayoutTest {
    private val large = listOf(listOf(1, 2, 3), listOf(4, 5, 6, 7))

    @Test
    fun `rows keep their shape when there is room`() {
        assertEquals(large, arrangeCards(large, width = 340f, height = 200f, fontScale = 1f))
    }

    @Test
    fun `every remaining card fits at any size and font scale`() {
        for (width in listOf(60f, 110f, 180f, 250f, 340f)) for (height in listOf(20f, 40f, 90f, 200f)) {
            for (scale in listOf(0.85f, 1f, 1.3f, 2f)) {
                val rows = arrangeCards(large, width, height, scale)
                val size = "$width x $height at $scale gives $rows"
                assertTrue(size, rows.isNotEmpty() && rows.flatten().first() == 1)
                assertEquals(size, large.flatten().take(rows.flatten().size), rows.flatten())
                if (rows.maxOf { it.size } > 1) assertTrue(size, cardWidth(width, rows.maxOf { it.size }) >= 69.9f * scale)
                if (rows.size > 1) assertTrue(size, rows.size * (26f * scale + GAP) <= height)
            }
        }
    }

    @Test
    fun `long values get smaller text, within limits`() {
        assertTrue(valueTextSize(4, 60f, 40f, 1f) > valueTextSize(9, 60f, 40f, 1f))
        assertEquals(32f, valueTextSize(1, 500f, 500f, 1f), 0f)
        assertEquals(11f, valueTextSize(20, 20f, 10f, 2f), 0f)
        assertEquals(15f, smallTextSize(8, 200f, 130f, 1f), 0f)
        assertEquals(11f, smallTextSize(15, 74f, 130f, 1f), 0f)
    }

    @Test
    fun `the PV note keeps input numbers and skips idle inputs`() {
        val inputs = formatPvInputs(listOf(2_500.0, 0.0, 2_320.0), 4_820.0, Locale.US)
        assertEquals(
            listOf(
                PvInput(1, FormattedValue("2.5", EnergyUnit.Kilowatts)),
                PvInput(3, FormattedValue("2.3", EnergyUnit.Kilowatts)),
            ),
            inputs,
        )
        assertTrue(formatPvInputs(listOf(0.0, 0.0), 0.0, Locale.US).isEmpty())
        assertTrue(isInverterInput(-120.0))
        assertFalse(isInverterInput(-0.2))
    }
}
