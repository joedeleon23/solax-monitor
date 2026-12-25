package com.solaxmonitor.app.ui

import java.text.NumberFormat
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

// Plain Kotlin without Android classes, so ordinary unit tests can call everything in this file.

enum class EnergyUnit { Watts, Kilowatts, KilowattHours, Percent, KilowattPeak, Volts, Amps, Hertz, Celsius }

enum class BatteryDirection { Charging, Discharging, Idle }

enum class GridDirection { Export, Import, NoFlow }

/** A number that is ready to show. The unit is separate, because it is written and spoken differently. */
data class FormattedValue(val number: String, val unit: EnergyUnit)

/** Always positive. The direction is shown in words next to it. */
fun formatPower(watts: Double, locale: Locale): FormattedValue {
    val whole = wholeWatts(watts)
    return if (whole < 1_000) {
        FormattedValue(formatNumber(whole.toDouble(), 0, locale), EnergyUnit.Watts)
    } else {
        FormattedValue(formatNumber(abs(watts) / 1_000, 2, locale), EnergyUnit.Kilowatts)
    }
}

fun formatEnergy(kwh: Double, locale: Locale) = FormattedValue(formatNumber(kwh, 1, locale), EnergyUnit.KilowattHours)

fun formatPercent(percent: Double, locale: Locale) = FormattedValue(formatNumber(percent, 0, locale), EnergyUnit.Percent)

/** Voltage, current and similar values, with the same single decimal as the SolaX app. */
fun formatMeasured(value: Double, unit: EnergyUnit, locale: Locale) = FormattedValue(formatNumber(value, 1, locale), unit)

fun formatCount(value: Double, locale: Locale): String = formatNumber(value, 0, locale)

/** False for a value that is shown as 0 W. */
fun hasPower(watts: Double?): Boolean = watts != null && wholeWatts(watts) != 0L

/** One PV input. [number] is 1 for PV1. */
data class PvInput(val number: Int, val value: FormattedValue)

/** The inputs above 0 W, in the unit [formatPower] picks for the total, so a note under the total can leave it out. */
fun formatPvInputs(inputWatts: List<Double>, totalWatts: Double, locale: Locale): List<PvInput> {
    val unit = formatPower(totalWatts, locale).unit
    return inputWatts.mapIndexedNotNull { index, watts ->
        when {
            watts <= 0 || wholeWatts(watts) == 0L -> null
            unit == EnergyUnit.Watts -> PvInput(index + 1, FormattedValue(formatNumber(watts, 0, locale), unit))
            else -> PvInput(index + 1, FormattedValue(formatNumber(watts / 1_000, 1, locale), unit))
        }
    }
}

/** Negative AC power: the inverter takes power in instead of delivering it. */
fun isInverterInput(acWatts: Double): Boolean = acWatts < 0 && wholeWatts(acWatts) != 0L

/** Positive: charging. A value that is shown as 0 W has no direction. */
fun batteryDirection(watts: Double): BatteryDirection = when {
    wholeWatts(watts) == 0L -> BatteryDirection.Idle
    watts > 0 -> BatteryDirection.Charging
    else -> BatteryDirection.Discharging
}

/** Positive: export. A value that is shown as 0 W has no direction. */
fun gridDirection(watts: Double): GridDirection = when {
    wholeWatts(watts) == 0L -> GridDirection.NoFlow
    watts > 0 -> GridDirection.Export
    else -> GridDirection.Import
}

/** False when the measurement time is unknown. The screen says so separately. */
fun isOldReading(measuredAtMillis: Long?, nowMillis: Long): Boolean =
    measuredAtMillis != null && nowMillis - measuredAtMillis > OLD_AFTER_MILLIS

fun isPaused(pausedUntilMillis: Long?, nowMillis: Long): Boolean =
    pausedUntilMillis != null && pausedUntilMillis > nowMillis

const val OLD_AFTER_MILLIS = 20 * 60 * 1_000L

private fun wholeWatts(watts: Double): Long = abs(watts).roundToLong()

private fun formatNumber(value: Double, decimals: Int, locale: Locale): String =
    NumberFormat.getNumberInstance(locale).apply {
        minimumFractionDigits = decimals
        maximumFractionDigits = decimals
    }.format(value)
