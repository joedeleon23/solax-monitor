package com.solaxmonitor.app.ui.widget

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.glance.unit.ColorProvider
import com.solaxmonitor.app.R
import com.solaxmonitor.app.data.live.LiveSnapshot
import com.solaxmonitor.app.data.live.OperatingMode
import com.solaxmonitor.app.ui.BatteryDirection
import com.solaxmonitor.app.ui.FormattedValue
import com.solaxmonitor.app.ui.GridDirection
import com.solaxmonitor.app.ui.batteryDirection
import com.solaxmonitor.app.ui.formatEnergy
import com.solaxmonitor.app.ui.formatPercent
import com.solaxmonitor.app.ui.formatPower
import com.solaxmonitor.app.ui.formatPvInputs
import com.solaxmonitor.app.ui.gridDirection
import com.solaxmonitor.app.ui.isInverterInput
import com.solaxmonitor.app.ui.label
import com.solaxmonitor.app.ui.shown
import com.solaxmonitor.app.ui.spoken
import com.solaxmonitor.app.ui.theme.DarkColors
import com.solaxmonitor.app.ui.theme.DarkEnergy
import com.solaxmonitor.app.ui.theme.EnergyColors
import com.solaxmonitor.app.ui.theme.LightColors
import com.solaxmonitor.app.ui.theme.LightEnergy
import androidx.glance.color.ColorProvider as dayNight

/** Each colour holds both versions, so the launcher switches with the system theme without a redraw. */
object WidgetColors {
    val panel = themed { it.background }
    val border = themed { it.outline }
    val card = themed { it.surfaceContainerHigh }
    val text = themed { it.onSurface }
    val muted = themed { it.onSurfaceVariant }
    val track = themed { it.outline.copy(alpha = 0.35f) }
    val fault = themed { it.errorContainer }
    val onFault = themed { it.onErrorContainer }
    val solar = energy { it.solar }
    val battery = energy { it.battery }
    val load = energy { it.load }
    val solarTint = energy { it.solar.copy(alpha = 0.16f) }
    val batteryTint = energy { it.battery.copy(alpha = 0.16f) }

    private fun themed(pick: (ColorScheme) -> Color) = dayNight(day = pick(LightColors), night = pick(DarkColors))
    private fun energy(pick: (EnergyColors) -> Color) = dayNight(day = pick(LightEnergy), night = pick(DarkEnergy))
}

enum class Metric { Pv, BatteryCharge, Load, Grid, BatteryPower, AcPower, Today }

/** Everything a card can show. The layout drops the note first, then shortens the label. The value always stays. */
class CardContent(
    val label: String,
    val shortLabel: String,
    val value: String,
    val color: ColorProvider,
    /** For TalkBack. Always complete, whatever the card has room for. */
    val description: String,
    val note: String?,
    /** Replaces the label where the note does not fit, so a direction is never lost. */
    val direction: String?,
    val progress: Float?,
)

fun Context.cardContent(metric: Metric, reading: LiveSnapshot): CardContent {
    val locale = resources.configuration.locales[0]
    return when (metric) {
        Metric.Pv -> {
            val inputs = formatPvInputs(reading.pvInputWatts, reading.pvWatts ?: 0.0, locale)
            card(
                R.string.metric_pv,
                R.string.widget_short_pv,
                reading.pvWatts?.let { formatPower(it, locale) },
                WidgetColors.solar,
                note = inputs.joinToString(getString(R.string.note_separator)) {
                    getString(R.string.pv_input, it.number, it.value.number)
                }.ifEmpty { null },
                spokenNote = inputs.joinToString {
                    getString(R.string.pv_input, it.number, getString(it.value.unit.spoken, it.value.number))
                }.ifEmpty { null },
            )
        }
        Metric.BatteryCharge -> card(
            R.string.metric_battery_soc,
            R.string.widget_short_battery,
            reading.batteryPercent?.let { formatPercent(it, locale) },
            WidgetColors.battery,
            progress = reading.batteryPercent?.let { (it / 100).toFloat().coerceIn(0f, 1f) },
        )
        Metric.Load -> card(
            R.string.metric_load,
            R.string.widget_short_load,
            reading.loadWatts?.let { formatPower(it, locale) },
            WidgetColors.load,
            note = getString(R.string.metric_calculated),
        )
        Metric.Grid -> if (reading.mode == OperatingMode.OffGrid) {
            val label = getString(R.string.metric_grid)
            val offGrid = getString(R.string.grid_off_grid)
            CardContent(label, label, offGrid, WidgetColors.text, "$label, $offGrid", null, null, null)
        } else {
            val direction = reading.gridWatts?.let(::gridDirection)
            val word = direction?.let { getString(it.label) }
            card(
                R.string.metric_grid,
                R.string.metric_grid,
                reading.gridWatts?.let { formatPower(it, locale) },
                if (direction == GridDirection.Export) WidgetColors.battery else WidgetColors.text,
                note = word,
                direction = word.takeUnless { direction == GridDirection.NoFlow },
            )
        }
        Metric.BatteryPower -> {
            val direction = reading.batteryWatts?.let(::batteryDirection)
            val word = direction?.let { getString(it.label) }
            card(
                R.string.metric_battery,
                R.string.widget_short_battery,
                reading.batteryWatts?.let { formatPower(it, locale) },
                WidgetColors.battery,
                note = word,
                direction = word.takeUnless { direction == BatteryDirection.Idle },
            )
        }
        Metric.AcPower -> {
            val input = reading.acWatts?.let(::isInverterInput)
            card(
                R.string.metric_ac,
                R.string.widget_short_ac,
                reading.acWatts?.let { formatPower(it, locale) },
                WidgetColors.text,
                note = input?.let { getString(if (it) R.string.ac_input else R.string.ac_output) },
                direction = if (input == true) getString(R.string.widget_short_ac_input) else null,
            )
        }
        Metric.Today -> card(
            R.string.metric_today,
            R.string.widget_short_today,
            reading.dailyYieldKwh?.let { formatEnergy(it, locale) },
            WidgetColors.solar,
        )
    }
}

private fun Context.card(
    @StringRes label: Int,
    @StringRes shortLabel: Int,
    value: FormattedValue?,
    color: ColorProvider,
    note: String? = null,
    spokenNote: String? = note,
    direction: String? = null,
    progress: Float? = null,
): CardContent {
    val spoken = value?.let { getString(it.unit.spoken, it.number) } ?: getString(R.string.value_none_description)
    return CardContent(
        label = getString(label),
        shortLabel = getString(shortLabel),
        value = value?.let { getString(it.unit.shown, it.number) } ?: getString(R.string.value_none),
        color = color,
        description = listOfNotNull(getString(label), spoken, spokenNote).joinToString(),
        note = note,
        direction = direction,
        progress = progress,
    )
}
