package com.solaxmonitor.app.ui.history

import android.text.format.DateFormat
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.solaxmonitor.app.R
import com.solaxmonitor.app.data.api.ApiError
import com.solaxmonitor.app.data.history.EnergyBar
import com.solaxmonitor.app.data.history.PowerPoint
import com.solaxmonitor.app.ui.FormattedValue
import com.solaxmonitor.app.ui.batteryDirection
import com.solaxmonitor.app.ui.formatEnergy
import com.solaxmonitor.app.ui.formatPercent
import com.solaxmonitor.app.ui.formatPower
import com.solaxmonitor.app.ui.gridDirection
import com.solaxmonitor.app.ui.label
import com.solaxmonitor.app.ui.message
import com.solaxmonitor.app.ui.shown
import com.solaxmonitor.app.ui.spoken
import com.solaxmonitor.app.ui.theme.SolaxMonitorTheme
import com.solaxmonitor.app.ui.theme.energyColors
import java.time.LocalDate
import java.time.Month
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

/** The dash pattern, in dp, tells the lines apart without colour. An empty pattern is a solid line. */
private enum class PowerSeries(
    @StringRes val label: Int,
    @StringRes val legend: Int,
    val dash: List<Float>,
    val watts: (PowerPoint) -> Double?,
) {
    Pv(R.string.history_pv, R.string.history_pv, emptyList(), { it.pvWatts }),
    Load(R.string.history_load, R.string.history_load_legend, listOf(10f, 5f), { it.loadWatts }),
    Battery(R.string.history_battery, R.string.history_battery_legend, listOf(3f, 3f), { it.batteryWatts }),
    Grid(R.string.history_grid, R.string.history_grid_legend, listOf(12f, 4f, 3f, 4f), { it.gridWatts }),
}

private class EnergySide(@StringRes val label: Int, val kwh: (EnergyBar) -> Double?)

/** [up] is drawn above zero and [down] below, on the same sides as in the day chart. */
private enum class EnergyGroup(
    @StringRes val label: Int,
    val up: EnergySide,
    val down: EnergySide? = null,
    @StringRes val legend: Int? = null,
) {
    Production(R.string.history_production, EnergySide(R.string.history_pv) { it.pvKwh }),
    Load(R.string.history_load, EnergySide(R.string.history_load) { it.loadKwh }),
    Grid(
        R.string.history_grid,
        EnergySide(R.string.history_export) { it.exportKwh },
        EnergySide(R.string.history_import) { it.importKwh },
        R.string.history_grid_legend,
    ),
    Battery(
        R.string.history_battery,
        EnergySide(R.string.history_charged) { it.chargedKwh },
        EnergySide(R.string.history_discharged) { it.dischargedKwh },
        R.string.history_battery_legend,
    ),
}

/** One value with its name. Null means SolaX did not report it. */
private class Reading(@StringRes val label: Int, val value: FormattedValue?, @StringRes val direction: Int? = null)

@Composable
fun HistoryScreen(
    onReplaceCredentials: () -> Unit,
    onChooseInverter: () -> Unit,
    viewModel: HistoryViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LifecycleResumeEffect(viewModel) {
        viewModel.checkToday()
        onPauseOrDispose { }
    }
    HistoryContent(
        state = state,
        onType = viewModel::setType,
        onMove = viewModel::move,
        onCurrent = viewModel::goToCurrent,
        onReload = viewModel::reload,
        onReplaceCredentials = onReplaceCredentials,
        onChooseInverter = onChooseInverter,
    )
}

@Composable
private fun HistoryContent(
    state: HistoryState,
    onType: (PeriodType) -> Unit,
    onMove: (Int) -> Unit,
    onCurrent: () -> Unit,
    onReload: () -> Unit,
    onReplaceCredentials: () -> Unit,
    onChooseInverter: () -> Unit,
) {
    val locale = LocalConfiguration.current.locales[0]
    var hidden by rememberSaveable { mutableStateOf(setOf<PowerSeries>()) }
    var group by rememberSaveable { mutableStateOf(EnergyGroup.Production) }
    var showValues by rememberSaveable { mutableStateOf(false) }
    val series = PowerSeries.entries.filter { it !in hidden }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { PeriodPicker(state, locale, onType, onMove, onCurrent, onReload) }
        item { StatusMessage(state, onReload, onReplaceCredentials, onChooseInverter) }
        when (val data = state.data) {
            null -> Unit
            is HistoryData.Power -> if (data.points.isNotEmpty()) {
                item {
                    DayCharts(state, data.points, series, locale) { tapped ->
                        hidden = if (tapped in hidden) hidden - tapped else hidden + tapped
                    }
                }
                item { ValuesSwitch(showValues) { showValues = it } }
                if (showValues) {
                    items(data.points) { point ->
                        ValueRow(clockTime(point.minuteOfDay, locale), powerReadings(point, series, locale))
                    }
                }
            }
            is HistoryData.Energy -> if (data.bars.isNotEmpty()) {
                item { EnergyChart(state, data.bars, group, locale) { group = it } }
                item { ValuesSwitch(showValues) { showValues = it } }
                if (showValues) {
                    items(data.bars) { bar -> ValueRow(barTitle(state, bar, locale), energyReadings(bar, group, locale)) }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PeriodPicker(
    state: HistoryState,
    locale: Locale,
    onType: (PeriodType) -> Unit,
    onMove: (Int) -> Unit,
    onCurrent: () -> Unit,
    onReload: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PeriodType.entries.forEach { type ->
                val label = when (type) {
                    PeriodType.Day -> R.string.history_day
                    PeriodType.Month -> R.string.history_month
                    PeriodType.Year -> R.string.history_year
                }
                ChoiceChip(label, state.type == type) { onType(type) }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton({ onMove(-1) }, Modifier.size(48.dp)) {
                Icon(painterResource(R.drawable.ic_back), stringResource(R.string.history_previous))
            }
            Text(
                periodTitle(state.type, state.date, locale),
                Modifier.weight(1f).semantics {
                    heading()
                    liveRegion = LiveRegionMode.Polite
                },
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center,
            )
            IconButton({ onMove(1) }, Modifier.size(48.dp), enabled = !state.isCurrent) {
                Icon(
                    painterResource(R.drawable.ic_back),
                    stringResource(R.string.history_next),
                    Modifier.rotate(180f),
                )
            }
        }
        val buttonModifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
        if (!state.isCurrent) {
            val label = when (state.type) {
                PeriodType.Day -> R.string.history_go_today
                PeriodType.Month -> R.string.history_go_month
                PeriodType.Year -> R.string.history_go_year
            }
            OutlinedButton(onCurrent, buttonModifier) { Text(stringResource(label)) }
        } else if (state.error == null && !state.needsInverter) {
            // A finished period does not change, so only the current one can be refreshed.
            OutlinedButton(onReload, buttonModifier, enabled = !state.loading) { Text(stringResource(R.string.refresh)) }
        }
    }
}

@Composable
private fun StatusMessage(
    state: HistoryState,
    onReload: () -> Unit,
    onReplaceCredentials: () -> Unit,
    onChooseInverter: () -> Unit,
) {
    val empty = when (val data = state.data) {
        null -> false
        is HistoryData.Power -> data.points.isEmpty()
        is HistoryData.Energy -> data.bars.isEmpty()
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Stays in the layout even without a message, so TalkBack announces every new one.
        Box(Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
            when {
                state.loading -> Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(Modifier.size(24.dp))
                    Text(stringResource(if (state.data == null) R.string.loading else R.string.refreshing))
                }
                state.error != null -> Surface(
                    Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                ) {
                    Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(painterResource(R.drawable.ic_warning), contentDescription = null, Modifier.size(20.dp))
                        Text(stringResource(state.error.message), Modifier.weight(1f))
                    }
                }
                state.needsInverter -> Text(stringResource(R.string.selection_needed))
                empty -> Text(stringResource(R.string.history_empty))
            }
        }
        val buttonModifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
        if (state.needsInverter) {
            Button(onChooseInverter, buttonModifier) { Text(stringResource(R.string.selection_choose)) }
        }
        if (state.error != null) {
            Button(onReload, buttonModifier) { Text(stringResource(R.string.retry)) }
            if (state.error == ApiError.Authentication || state.error == ApiError.NotConfigured) {
                OutlinedButton(onReplaceCredentials, buttonModifier) { Text(stringResource(R.string.settings_replace)) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DayCharts(
    state: HistoryState,
    points: List<PowerPoint>,
    series: List<PowerSeries>,
    locale: Locale,
    onToggle: (PowerSeries) -> Unit,
) {
    var selectedMinute by remember(state.date) { mutableStateOf<Int?>(null) }
    val selected = selectedMinute?.let { nearestPoint(points, it) }
    val selectedAt = selected?.let { it.minuteOfDay.toFloat() / MINUTES_PER_DAY }
    val onSelect = { fraction: Float -> selectedMinute = (fraction * MINUTES_PER_DAY).roundToInt() }
    val title = periodTitle(state.type, state.date, locale)
    val hours = XAxis(24, listOf(3, 6, 12, 24), { it / 24f }) { clockTime(it * 60, locale) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ChartCard {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PowerSeries.entries.forEach { ChoiceChip(it.label, it in series) { onToggle(it) } }
            }
            val values = series.flatMap { points.mapNotNull(it.watts) }
            if (values.isEmpty()) {
                Text(stringResource(R.string.history_no_series))
            } else {
                val ticks = axisTicks(values, minSpan = 100.0)
                val kilowatts = usesKilowatts(ticks)
                val unit = stringResource(if (kilowatts) R.string.history_unit_kilowatts else R.string.history_unit_watts)
                val lines = series.map { DrawnLine(lineSegments(points, value = it.watts), it.color(), it.dash) }
                val summary = series.map { one ->
                    PeakText(peaks(points, one.watts), { powerReading(one, it, locale) }) {
                        clockTime(it.minuteOfDay, locale)
                    }.text(one.label)
                }.joinToString(". ")
                AxisTitle(stringResource(R.string.history_power_axis, unit))
                Chart(
                    ticks = ticks,
                    tickText = { axisNumber(if (kilowatts) it / 1_000 else it, locale) },
                    xAxis = hours,
                    description = stringResource(R.string.history_chart_description, title, summary),
                    height = 240.dp,
                    selectedAt = selectedAt,
                    onSelect = onSelect,
                ) { area -> lines.forEach { drawSeries(it, area) } }
                series.forEach { LegendRow(it) }
                Selection(selected?.let { clockTime(it.minuteOfDay, locale) }) {
                    selected?.let { powerReadings(it, series, locale) }.orEmpty()
                }
            }
        }
        if (points.any { it.batteryPercent != null }) {
            ChartCard {
                val line = DrawnLine(
                    lineSegments(points) { it.batteryPercent },
                    MaterialTheme.energyColors.battery,
                    emptyList(),
                )
                val summary = PeakText(peaks(points) { it.batteryPercent }, { percentReading(it, locale) }) {
                    clockTime(it.minuteOfDay, locale)
                }.text(R.string.metric_battery_soc)
                AxisTitle(stringResource(R.string.history_percent_axis))
                Chart(
                    ticks = listOf(0.0, 25.0, 50.0, 75.0, 100.0),
                    tickText = { axisNumber(it, locale) },
                    xAxis = hours,
                    description = stringResource(R.string.history_chart_description, title, summary),
                    height = 160.dp,
                    selectedAt = selectedAt,
                    onSelect = onSelect,
                ) { area -> drawSeries(line, area) }
                Selection(selected?.let { clockTime(it.minuteOfDay, locale) }) {
                    listOfNotNull(selected?.let { percentReading(it, locale) })
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EnergyChart(
    state: HistoryState,
    bars: List<EnergyBar>,
    group: EnergyGroup,
    locale: Locale,
    onGroup: (EnergyGroup) -> Unit,
) {
    var selectedPeriod by remember(state.type, state.date) { mutableStateOf<Int?>(null) }
    val selected = selectedPeriod?.let { nearestBar(bars, it) }
    val slots = barSlots(state.type, state.date)
    val sides = listOfNotNull(group.up, group.down)

    ChartCard {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            EnergyGroup.entries.forEach { ChoiceChip(it.label, it == group) { onGroup(it) } }
        }
        ValueRow(
            stringResource(R.string.history_total),
            sides.map { side -> Reading(side.label, total(bars, side.kwh)?.let { formatEnergy(it, locale) }) },
        )
        if (group == EnergyGroup.Load) Text(stringResource(R.string.history_load_note))

        val down = group.down
        val values = bars.mapNotNull(group.up.kwh) + down?.let { side -> bars.mapNotNull(side.kwh).map { -it } }.orEmpty()
        if (values.isEmpty()) {
            Text(stringResource(R.string.history_empty))
        } else {
            val color = group.color()
            val xAxis = XAxis(
                count = slots - 1,
                steps = if (state.type == PeriodType.Year) listOf(1, 2, 3, 6) else listOf(1, 2, 5, 10, 15),
                fraction = { (it + 0.5f) / slots },
            ) { index ->
                if (state.type == PeriodType.Year) {
                    Month.of(index + 1).getDisplayName(TextStyle.SHORT_STANDALONE, locale)
                } else {
                    axisNumber(index + 1.0, locale)
                }
            }
            val summary = sides.map { side ->
                PeakText(peaks(bars, side.kwh), { energyReading(side, it, locale) }) { barTitle(state, it, locale) }
                    .text(side.label)
            }.joinToString(". ")
            AxisTitle(stringResource(R.string.history_energy_axis))
            Chart(
                ticks = axisTicks(values, minSpan = 1.0),
                tickText = { axisNumber(it, locale) },
                xAxis = xAxis,
                description = stringResource(
                    R.string.history_chart_description,
                    periodTitle(state.type, state.date, locale),
                    summary,
                ),
                height = 240.dp,
                selectedAt = selected?.let { (it.period - 0.5f) / slots },
                onSelect = { fraction -> selectedPeriod = (fraction * slots).toInt() + 1 },
            ) { area ->
                bars.forEach { bar ->
                    val left = area.x((bar.period - 0.85f) / slots)
                    val width = area.width * 0.7f / slots
                    group.up.kwh(bar)?.let { drawBar(area, left, width, it, color) }
                    down?.kwh?.invoke(bar)?.let { drawBar(area, left, width, -it, color) }
                }
            }
            group.legend?.let { Text(stringResource(it), style = MaterialTheme.typography.bodyMedium) }
            Selection(selected?.let { barTitle(state, it, locale) }) {
                selected?.let { energyReadings(it, group, locale) }.orEmpty()
            }
        }
    }
}

@Composable
private fun ChartCard(content: @Composable () -> Unit) {
    Surface(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
    }
}

@Composable
private fun AxisTitle(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun ChoiceChip(@StringRes label: Int, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(stringResource(label)) },
        // The tick shows the selection without relying on colour. TalkBack reads the chip's own selected state.
        leadingIcon = if (selected) {
            { Icon(painterResource(R.drawable.ic_check), contentDescription = null, Modifier.size(18.dp)) }
        } else {
            null
        },
    )
}

@Composable
private fun LegendRow(series: PowerSeries) {
    val color = series.color()
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(width = 36.dp, height = 12.dp)) {
            drawLine(
                color,
                Offset(0f, size.height / 2),
                Offset(size.width, size.height / 2),
                strokeWidth = LINE_WIDTH.toPx(),
                pathEffect = dashes(series.dash),
            )
        }
        Text(stringResource(series.legend), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
    }
}

/** A null [title] means nothing is selected yet. */
@Composable
private fun Selection(title: String?, readings: @Composable () -> List<Reading>) {
    if (title == null) {
        Text(stringResource(R.string.history_hint), style = MaterialTheme.typography.bodyMedium)
    } else {
        ValueRow(title, readings())
    }
}

@Composable
private fun ValueRow(title: String, readings: List<Reading>) {
    val description = (listOf(title) + readings.map { it.text(spoken = true) }).joinToString(", ")
    Column(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = description }) {
        Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        readings.forEach { Text(it.text(spoken = false), style = MaterialTheme.typography.bodyLarge) }
        HorizontalDivider(Modifier.padding(top = 8.dp))
    }
}

@Composable
private fun ValuesSwitch(checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(checked, role = Role.Switch, onValueChange = onChange)
            .heightIn(min = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.history_show_values), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Switch(checked, onCheckedChange = null)
    }
}

@Composable
private fun Reading.text(spoken: Boolean): String {
    val number = when {
        value == null -> stringResource(R.string.value_none_description)
        spoken -> stringResource(value.unit.spoken, value.number)
        else -> stringResource(value.unit.shown, value.number)
    }
    return if (direction == null) {
        stringResource(R.string.history_value, stringResource(label), number)
    } else {
        stringResource(R.string.history_value_direction, stringResource(label), number, stringResource(direction))
    }
}

private fun powerReading(series: PowerSeries, point: PowerPoint, locale: Locale): Reading {
    val watts = series.watts(point)
    val direction = when (series) {
        PowerSeries.Battery -> watts?.let { batteryDirection(it).label }
        PowerSeries.Grid -> watts?.let { gridDirection(it).label }
        else -> null
    }
    return Reading(series.label, watts?.let { formatPower(it, locale) }, direction)
}

private fun percentReading(point: PowerPoint, locale: Locale) =
    Reading(R.string.metric_battery_soc, point.batteryPercent?.let { formatPercent(it, locale) })

private fun powerReadings(point: PowerPoint, series: List<PowerSeries>, locale: Locale): List<Reading> =
    series.map { powerReading(it, point, locale) } + percentReading(point, locale)

private fun energyReading(side: EnergySide, bar: EnergyBar, locale: Locale) =
    Reading(side.label, side.kwh(bar)?.let { formatEnergy(it, locale) })

private fun energyReadings(bar: EnergyBar, group: EnergyGroup, locale: Locale): List<Reading> =
    listOfNotNull(group.up, group.down).map { energyReading(it, bar, locale) }

/** Says the highest values and when they happened, for the description of a chart. */
private class PeakText<T>(val items: List<T>, val reading: (T) -> Reading, val time: (T) -> String)

@Composable
private fun <T> PeakText<T>.text(@StringRes label: Int): String =
    if (items.isEmpty()) {
        Reading(label, null).text(spoken = true)
    } else {
        items.map { stringResource(R.string.history_peak, reading(it).text(spoken = true), time(it)) }.joinToString(". ")
    }

private fun periodTitle(type: PeriodType, date: LocalDate, locale: Locale): String = when (type) {
    PeriodType.Day -> DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)
    PeriodType.Month -> DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "yMMMM"), locale)
    PeriodType.Year -> DateTimeFormatter.ofPattern("y", locale)
}.format(date)

private fun barTitle(state: HistoryState, bar: EnergyBar, locale: Locale): String =
    if (state.type == PeriodType.Year) {
        periodTitle(PeriodType.Month, state.date.withDayOfMonth(1).withMonth(bar.period), locale)
    } else {
        periodTitle(PeriodType.Day, state.date.withDayOfMonth(bar.period), locale)
    }

@Composable
private fun PowerSeries.color(): Color = when (this) {
    PowerSeries.Pv -> MaterialTheme.energyColors.solar
    PowerSeries.Load -> MaterialTheme.energyColors.load
    PowerSeries.Battery -> MaterialTheme.energyColors.battery
    PowerSeries.Grid -> gridColor()
}

@Composable
private fun EnergyGroup.color(): Color = when (this) {
    EnergyGroup.Production -> MaterialTheme.energyColors.solar
    EnergyGroup.Load -> MaterialTheme.energyColors.load
    EnergyGroup.Battery -> MaterialTheme.energyColors.battery
    EnergyGroup.Grid -> gridColor()
}

/** Violet, because amber, blue and green already have a meaning. */
@Composable
private fun gridColor(): Color =
    if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) Color(0xFFC4B5FD) else Color(0xFF6D28D9)

/** Labels sit at the positions 0 to [count]. [steps] lists the distances allowed when not every label fits. */
private class XAxis(
    val count: Int,
    val steps: List<Int>,
    val fraction: (Int) -> Float,
    val label: (Int) -> String,
)

private class DrawnLine(val segments: List<List<ChartPoint>>, val color: Color, val dash: List<Float>)

/** Axes, labels and selection. [draw] adds the data. [selectedAt] and [onSelect] use 0 for the left end and 1 for the right. */
@Composable
private fun Chart(
    ticks: List<Double>,
    tickText: (Double) -> String,
    xAxis: XAxis,
    description: String,
    height: Dp,
    selectedAt: Float?,
    onSelect: (Float) -> Unit,
    draw: DrawScope.(ChartArea) -> Unit,
) {
    val measurer = rememberTextMeasurer(cacheSize = 64)
    val style = MaterialTheme.typography.labelMedium
    val textColor = MaterialTheme.colorScheme.onSurfaceVariant
    val lineColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
    val selectionColor = MaterialTheme.colorScheme.onSurface
    val tickLabels = ticks.map { measurer.measure(tickText(it), style) }
    val labelHeight = tickLabels.maxOf { it.size.height }.toFloat()
    val space = with(LocalDensity.current) { 6.dp.toPx() }
    val left = tickLabels.maxOf { it.size.width } + space
    val currentOnSelect by rememberUpdatedState(onSelect)
    val select = { x: Float, width: Int -> currentOnSelect(((x - left) / (width - left)).coerceIn(0f, 1f)) }

    Canvas(
        Modifier
            .fillMaxWidth()
            .height(height)
            .pointerInput(left) { detectTapGestures { select(it.x, size.width) } }
            // Only sideways, so the page still scrolls when a finger moves up or down over the chart.
            .pointerInput(left) {
                detectHorizontalDragGestures(onDragStart = { select(it.x, size.width) }) { change, _ ->
                    select(change.position.x, size.width)
                }
            }
            .clearAndSetSemantics { contentDescription = description },
    ) {
        val top = labelHeight / 2
        val area = ChartArea(
            left, top, size.width - left, size.height - top - labelHeight - space, ticks.first(), ticks.last(),
        )
        val zero = ticks.indexOf(0.0)
        val every = labelEvery(listOf(1, 2, 5), area.height / (ticks.size - 1), labelHeight)
        ticks.forEachIndexed { index, tick ->
            val y = area.y(tick)
            drawLine(
                if (index == zero) textColor else lineColor,
                Offset(left, y),
                Offset(size.width, y),
                strokeWidth = 1.dp.toPx(),
            )
            if ((index - zero) % every == 0) {
                val label = tickLabels[index]
                drawText(label, color = textColor, topLeft = Offset(left - space - label.size.width, y - top))
            }
        }

        val names = (0..xAxis.count).map { measurer.measure(xAxis.label(it), style) }
        val step = labelEvery(
            xAxis.steps,
            area.width * (xAxis.fraction(1) - xAxis.fraction(0)),
            names.maxOf { it.size.width }.toFloat(),
        )
        for (index in 0..xAxis.count step step) {
            val width = names[index].size.width
            val x = (area.x(xAxis.fraction(index)) - width / 2f).coerceAtMost(size.width - width).coerceAtLeast(0f)
            drawText(names[index], color = textColor, topLeft = Offset(x, size.height - labelHeight))
        }

        draw(area)
        if (selectedAt != null) {
            val x = area.x(selectedAt)
            drawLine(selectionColor, Offset(x, top), Offset(x, top + area.height), strokeWidth = 2.dp.toPx())
        }
    }
}

private fun DrawScope.drawSeries(line: DrawnLine, area: ChartArea) {
    fun position(point: ChartPoint) =
        Offset(area.x(point.minuteOfDay.toFloat() / MINUTES_PER_DAY), area.y(point.value))

    val stroke = Stroke(LINE_WIDTH.toPx(), join = StrokeJoin.Round, pathEffect = dashes(line.dash))
    line.segments.forEach { segment ->
        val start = position(segment.first())
        if (segment.size == 1) {
            // A line needs two points, so a single reading between gaps becomes a dot.
            drawCircle(line.color, LINE_WIDTH.toPx(), start)
        } else {
            val path = Path()
            path.moveTo(start.x, start.y)
            segment.drop(1).forEach { point -> position(point).let { path.lineTo(it.x, it.y) } }
            drawPath(path, line.color, style = stroke)
        }
    }
}

/** A reported 0 stays visible as a thin line. A missing value draws nothing. */
private fun DrawScope.drawBar(area: ChartArea, left: Float, width: Float, kwh: Double, color: Color) {
    val zero = area.y(0.0)
    val end = area.y(kwh)
    drawRect(
        color,
        Offset(left, minOf(zero, end)),
        Size(width, maxOf(zero, end) - minOf(zero, end)),
    )
    drawLine(color, Offset(left, zero), Offset(left + width, zero), strokeWidth = 2.dp.toPx())
}

private fun DrawScope.dashes(pattern: List<Float>): PathEffect? =
    if (pattern.isEmpty()) null else PathEffect.dashPathEffect(FloatArray(pattern.size) { pattern[it].dp.toPx() })

private val LINE_WIDTH = 2.5.dp

@Preview
@Preview(fontScale = 2f)
@Composable
private fun HistoryPreview() {
    val points = (0..80).map {
        PowerPoint(it * 15, it * 40.0, 600.0, if (it in 30..40) null else -300.0, it * 20.0 - 800, it.toDouble())
    }
    val state = HistoryState(
        PeriodType.Day, LocalDate.of(2026, 1, 1), isCurrent = false, loading = false, data = HistoryData.Power(points),
    )
    SolaxMonitorTheme(darkTheme = true) {
        Surface { HistoryContent(state, {}, {}, {}, {}, {}, {}) }
    }
}
