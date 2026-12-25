package com.solaxmonitor.app.ui.history

import com.solaxmonitor.app.data.history.EnergyBar
import com.solaxmonitor.app.data.history.PowerPoint
import java.text.NumberFormat
import java.time.LocalDate
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

// Plain Kotlin without Android or Compose classes, so ordinary unit tests can call everything in this file.

enum class PeriodType { Day, Month, Year }

const val MINUTES_PER_DAY = 24 * 60

fun periodStart(type: PeriodType, date: LocalDate): LocalDate = when (type) {
    PeriodType.Day -> date
    PeriodType.Month -> date.withDayOfMonth(1)
    PeriodType.Year -> date.withDayOfYear(1)
}

/** Also true for a later period, which is only possible if the phone clock was moved back. */
fun isCurrentPeriod(type: PeriodType, date: LocalDate, today: LocalDate): Boolean =
    periodStart(type, date) >= periodStart(type, today)

/** Never returns a date after [today]. */
fun shiftPeriod(type: PeriodType, date: LocalDate, by: Int, today: LocalDate): LocalDate {
    val moved = when (type) {
        PeriodType.Day -> date.plusDays(by.toLong())
        PeriodType.Month -> date.plusMonths(by.toLong())
        PeriodType.Year -> date.plusYears(by.toLong())
    }
    return if (moved > today) today else moved
}

/** Number of bars that fit on the axis: the days of a month, or the months of a year. */
fun barSlots(type: PeriodType, date: LocalDate): Int = if (type == PeriodType.Year) 12 else date.lengthOfMonth()

/** Drops days and months that do not exist or have not started, so they are never listed as 0. */
fun startedBars(bars: List<EnergyBar>, type: PeriodType, date: LocalDate, today: LocalDate): List<EnergyBar> {
    val last = when {
        !isCurrentPeriod(type, date, today) -> barSlots(type, date)
        type == PeriodType.Year -> today.monthValue
        else -> today.dayOfMonth
    }
    return bars.filter { it.period in 1..last }
}

/** Evenly spaced round values that contain every one of [values] and always 0. [minSpan] keeps noise from filling the chart. */
fun axisTicks(values: List<Double>, minSpan: Double, count: Int = 4): List<Double> {
    val low = minOf(0.0, values.minOrNull() ?: 0.0)
    val high = maxOf(0.0, values.maxOrNull() ?: 0.0)
    val rough = maxOf(high - low, minSpan) / count
    val magnitude = 10.0.pow(floor(log10(rough)))
    val step = magnitude * (listOf(1.0, 2.0, 5.0).firstOrNull { it * magnitude >= rough * (1 - ROUNDING) } ?: 10.0)
    val first = floor(low / step + ROUNDING).toInt()
    val last = ceil(high / step - ROUNDING).toInt().coerceAtLeast(first + 1)
    return (first..last).map { it * step }
}

fun usesKilowatts(ticks: List<Double>): Boolean = ticks.any { abs(it) >= 1_000 }

/** At most two decimals and no trailing zeros. Keeps the minus sign, because the words above and below zero explain it. */
fun axisNumber(value: Double, locale: Locale): String =
    NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = 2 }.format(value)

/** "9:05", and "24:00" for the end of the day. */
fun clockTime(minuteOfDay: Int, locale: Locale): String =
    String.format(locale, "%d:%02d", minuteOfDay / 60, minuteOfDay % 60)

/** The smallest of [steps] that leaves room between labels, or the largest if none does. */
fun labelEvery(steps: List<Int>, spacePerUnit: Float, labelSize: Float): Int =
    steps.firstOrNull { it * spacePerUnit >= labelSize * LABEL_ROOM } ?: steps.last()

data class ChartPoint(val minuteOfDay: Int, val value: Double)

/** Pieces of a line. A null, or more than [maxGapMinutes] without a point, starts a new piece. */
fun lineSegments(
    points: List<PowerPoint>,
    maxGapMinutes: Int = 30,
    value: (PowerPoint) -> Double?,
): List<List<ChartPoint>> {
    val segments = mutableListOf<MutableList<ChartPoint>>()
    var current: MutableList<ChartPoint>? = null
    for (point in points) {
        val number = value(point)
        if (number == null) {
            current = null
            continue
        }
        val segment = current?.takeIf { point.minuteOfDay - it.last().minuteOfDay <= maxGapMinutes }
            ?: mutableListOf<ChartPoint>().also { segments.add(it) }
        segment.add(ChartPoint(point.minuteOfDay, number))
        current = segment
    }
    return segments
}

fun nearestPoint(points: List<PowerPoint>, minuteOfDay: Int): PowerPoint? =
    points.minByOrNull { abs(it.minuteOfDay - minuteOfDay) }

fun nearestBar(bars: List<EnergyBar>, period: Int): EnergyBar? = bars.minByOrNull { abs(it.period - period) }

/** Null if SolaX reported no value at all, which is not the same as 0. */
fun total(bars: List<EnergyBar>, kwh: (EnergyBar) -> Double?): Double? =
    bars.mapNotNull(kwh).takeIf { it.isNotEmpty() }?.sum()

/** The highest value above zero and the lowest below zero. If every value is 0, the first one. Empty without values. */
fun <T> peaks(items: List<T>, value: (T) -> Double?): List<T> {
    val known = items.mapNotNull { item -> value(item)?.let { item to it } }
    val highest = known.filter { it.second > 0 }.maxByOrNull { it.second }
    val lowest = known.filter { it.second < 0 }.minByOrNull { it.second }
    return listOfNotNull(highest, lowest).ifEmpty { known.take(1) }.map { it.first }
}

/** Pixel positions inside a chart. [low] and [high] are the values at the bottom and top. */
class ChartArea(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
    private val low: Double,
    private val high: Double,
) {
    fun x(fraction: Float): Float = left + width * fraction

    fun y(value: Double): Float = top + height * ((high - value) / (high - low)).toFloat()
}

private const val ROUNDING = 1e-9

// The last label is moved left to stay inside the chart, so there has to be room for half a label more.
private const val LABEL_ROOM = 1.8f
