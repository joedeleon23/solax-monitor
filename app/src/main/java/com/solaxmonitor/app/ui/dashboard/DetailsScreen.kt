package com.solaxmonitor.app.ui.dashboard

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.solaxmonitor.app.R
import com.solaxmonitor.app.data.DisplaySettings
import com.solaxmonitor.app.data.live.BatteryDetails
import com.solaxmonitor.app.data.live.LiveSnapshot
import com.solaxmonitor.app.data.live.OperatingMode
import com.solaxmonitor.app.data.live.PowerLine
import com.solaxmonitor.app.ui.EnergyUnit
import com.solaxmonitor.app.ui.FormattedValue
import com.solaxmonitor.app.ui.LoadingScreen
import com.solaxmonitor.app.ui.ScreenHeader
import com.solaxmonitor.app.ui.batteryDirection
import com.solaxmonitor.app.ui.formatCount
import com.solaxmonitor.app.ui.formatEnergy
import com.solaxmonitor.app.ui.formatMeasured
import com.solaxmonitor.app.ui.formatPercent
import com.solaxmonitor.app.ui.formatPower
import com.solaxmonitor.app.ui.gridDirection
import com.solaxmonitor.app.ui.isInverterInput
import com.solaxmonitor.app.ui.label
import com.solaxmonitor.app.ui.shownText
import com.solaxmonitor.app.ui.spokenText
import kotlin.math.abs

@Composable
fun DetailsScreen(
    part: EnergyPart,
    onBack: () -> Unit,
    onReplaceCredentials: () -> Unit,
    onChooseInverter: () -> Unit,
    viewModel: DashboardViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val now = refreshWhileVisible(viewModel)
    val current = state ?: return LoadingScreen()
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ScreenHeader(part.label, onBack)
        StatusBanner(current, now, onReplaceCredentials, onChooseInverter)
        val reading = current.reading
        if (reading != null) {
            ReadingTime(reading, now)
            when (part) {
                EnergyPart.Solar -> SolarDetails(reading)
                EnergyPart.Grid -> GridDetails(reading)
                EnergyPart.Battery -> BatteryDetailsCards(reading)
                EnergyPart.Home -> HomeDetails(reading, current.homeKwhToday)
                EnergyPart.Inverter -> InverterDetails(reading, current.settings)
            }
        }
    }
}

@Composable
private fun SolarDetails(reading: LiveSnapshot) {
    DetailCard(R.string.detail_now) {
        PowerRow(R.string.detail_power, reading.pvWatts)
        MeasuredRow(R.string.detail_pv_size, reading.details.pvCapacityKwp, EnergyUnit.KilowattPeak)
        ValueRow(R.string.detail_pv_share, pvShare(reading)?.let { formatPercent(it * 100.0, locale()) })
    }
    LinesCard(R.string.detail_pv_inputs, reading.details.pvInputs) { stringResource(R.string.table_mppt, it.number) }
    DetailCard(R.string.detail_energy) {
        EnergyRow(R.string.metric_today, reading.dailyYieldKwh)
        EnergyRow(R.string.detail_solar_total, reading.totalYieldKwh)
    }
}

@Composable
private fun GridDetails(reading: LiveSnapshot) {
    val offGrid = reading.mode == OperatingMode.OffGrid
    if (offGrid) Note(R.string.detail_grid_off)
    DetailCard(R.string.detail_now) {
        TextRow(R.string.detail_status, stringResource(if (offGrid) R.string.grid_off_grid else reading.mode.label))
        PowerRow(R.string.detail_power, reading.gridWatts)
        if (!offGrid) {
            reading.gridWatts?.let { TextRow(R.string.detail_direction, stringResource(gridDirection(it).label)) }
        }
        MeasuredRow(R.string.detail_frequency, reading.details.gridHertz, EnergyUnit.Hertz)
    }
    AcCard(reading)
    val totals = reading.details.energy
    DetailCard(R.string.detail_energy) {
        EnergyRow(R.string.detail_imported_today, totals?.importedToday)
        EnergyRow(R.string.detail_exported_today, totals?.exportedToday)
        EnergyRow(R.string.detail_imported_total, totals?.imported)
        EnergyRow(R.string.detail_exported_total, totals?.exported)
    }
}

@Composable
private fun BatteryDetailsCards(reading: LiveSnapshot) {
    DetailCard(R.string.detail_now) {
        ValueRow(R.string.detail_charge, reading.batteryPercent?.let { formatPercent(it, locale()) })
        PowerRow(R.string.detail_power, reading.batteryWatts)
        reading.batteryWatts?.let { TextRow(R.string.detail_direction, stringResource(batteryDirection(it).label)) }
    }
    val batteries = reading.details.batteries
    batteries.forEachIndexed { index, battery ->
        val title = if (batteries.size == 1) {
            stringResource(R.string.part_battery)
        } else {
            stringResource(R.string.detail_battery_number, index + 1)
        }
        DetailCard(title) { BatteryRows(battery) }
    }
    Note(R.string.detail_battery_missing)
    val totals = reading.details.energy
    DetailCard(R.string.detail_energy) {
        EnergyRow(R.string.detail_charged_today, totals?.chargedToday)
        EnergyRow(R.string.detail_discharged_today, totals?.dischargedToday)
        EnergyRow(R.string.detail_charged_total, totals?.charged)
        EnergyRow(R.string.detail_discharged_total, totals?.discharged)
    }
}

@Composable
private fun BatteryRows(battery: BatteryDetails) {
    EnergyRow(R.string.detail_remaining, battery.remainingKwh)
    MeasuredRow(R.string.detail_temperature, battery.celsius, EnergyUnit.Celsius)
    MeasuredRow(R.string.detail_voltage, battery.volts, EnergyUnit.Volts)
    // The direction is written out above, so a minus sign would only confuse.
    MeasuredRow(R.string.detail_current, battery.amps?.let(::abs), EnergyUnit.Amps)
    ValueRow(R.string.detail_health, battery.healthPercent?.let { formatPercent(it, locale()) })
    TextRow(
        R.string.detail_cycles,
        battery.cycles?.let { formatCount(it, locale()) } ?: stringResource(R.string.value_none),
        battery.cycles?.let { formatCount(it, locale()) } ?: stringResource(R.string.value_none_description),
    )
}

@Composable
private fun HomeDetails(reading: LiveSnapshot, homeKwhToday: Double?) {
    DetailCard(R.string.detail_now) { PowerRow(R.string.detail_load, reading.loadWatts) }
    if (reading.mode == OperatingMode.OffGrid) EpsCard(reading) else AcCard(reading)
    DetailCard(R.string.detail_energy) { EnergyRow(R.string.detail_used_today, homeKwhToday) }
}

@Composable
private fun InverterDetails(reading: LiveSnapshot, settings: DisplaySettings) {
    val workMode = reading.details.workMode
    DetailCard(R.string.detail_now) {
        TextRow(R.string.detail_status, stringResource(reading.mode.label))
        TextRow(R.string.work_mode, stringResource(workMode?.label ?: R.string.work_mode_unknown))
        PowerRow(R.string.metric_ac, reading.acWatts)
        reading.acWatts?.let {
            TextRow(R.string.detail_direction, stringResource(if (isInverterInput(it)) R.string.ac_flow_input else R.string.ac_flow_output))
        }
        MeasuredRow(R.string.detail_temperature, reading.details.inverterCelsius, EnergyUnit.Celsius)
    }
    if (workMode == null) Note(R.string.work_mode_note)
    if (settings.workMode != null || settings.priority != null || settings.chargeSource != null || settings.backToGridPercent != null) {
        DetailCard(R.string.own_title) {
            settings.workMode?.let { TextRow(R.string.work_mode, stringResource(it.label)) }
            settings.priority?.let { TextRow(R.string.own_priority, stringResource(it.label)) }
            settings.chargeSource?.let { TextRow(R.string.own_charge_source, stringResource(it.label)) }
            settings.backToGridPercent?.let { ValueRow(R.string.own_back_to_grid, formatPercent(it.toDouble(), locale())) }
        }
    }
    AcCard(reading)
    EpsCard(reading)
}

@Composable
private fun EpsCard(reading: LiveSnapshot) {
    val eps = reading.details.eps
    if (eps.isNotEmpty() && eps.all { it.volts == null && it.amps == null }) {
        // A table with two empty columns looks broken.
        DetailCard(R.string.detail_eps) {
            PowerRow(R.string.detail_power, eps.mapNotNull { it.watts }.sum())
            Note(R.string.detail_eps_missing)
        }
    } else {
        PhasesCard(R.string.detail_eps, eps)
    }
}

@Composable
private fun AcCard(reading: LiveSnapshot) {
    PhasesCard(R.string.detail_ac, reading.details.ac)
    if (reading.mode == OperatingMode.OffGrid) Note(R.string.detail_ac_off)
}

@Composable
private fun PhasesCard(@StringRes title: Int, phases: List<PowerLine>) = LinesCard(title, phases) {
    val name = if (phases.size == 1) stringResource(R.string.table_phase_only) else stringResource(R.string.table_phase, it.number)
    if (it.watts?.let(::isInverterInput) == true) stringResource(R.string.table_input, name) else name
}

/** One row per PV input or phase, with voltage, current and power. */
@Composable
private fun LinesCard(@StringRes title: Int, lines: List<PowerLine>, name: @Composable (PowerLine) -> String) {
    if (lines.isEmpty()) return
    DetailCard(title) {
        // TalkBack reads the units with every value, so it does not need this row.
        TableRow(
            listOf("", stringResource(R.string.table_volts), stringResource(R.string.table_amps), stringResource(R.string.table_watts)),
            Modifier.clearAndSetSemantics {},
            header = true,
        )
        lines.forEach { line ->
            HorizontalDivider()
            val values = listOf(
                line.volts?.let { formatMeasured(it, EnergyUnit.Volts, locale()) },
                line.amps?.let { formatMeasured(it, EnergyUnit.Amps, locale()) },
                line.watts?.let { FormattedValue(formatCount(abs(it), locale()), EnergyUnit.Watts) },
            )
            val label = name(line)
            val description = (listOf(label) + values.map { it.spokenText() }).joinToString()
            TableRow(
                listOf(label) + values.map { it?.number ?: stringResource(R.string.value_none) },
                Modifier.clearAndSetSemantics { contentDescription = description },
            )
        }
    }
}

@Composable
private fun TableRow(cells: List<String>, modifier: Modifier, header: Boolean = false) {
    Row(modifier.fillMaxWidth().padding(vertical = 8.dp), Arrangement.spacedBy(4.dp)) {
        cells.forEachIndexed { index, text ->
            Text(
                text,
                Modifier.weight(1f),
                color = if (header) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                style = if (header) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyLarge,
                fontWeight = if (header || index == 0) null else FontWeight.Bold,
                textAlign = if (index == 0) TextAlign.Start else TextAlign.End,
            )
        }
    }
}

@Composable
private fun DetailCard(@StringRes title: Int, content: @Composable () -> Unit) = DetailCard(stringResource(title), content)

@Composable
internal fun DetailCard(title: String, content: @Composable () -> Unit) {
    Surface(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(title, Modifier.padding(bottom = 4.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
private fun Note(@StringRes text: Int) {
    Text(
        stringResource(text),
        Modifier.padding(horizontal = 4.dp),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun PowerRow(@StringRes label: Int, watts: Double?) = ValueRow(label, watts?.let { formatPower(it, locale()) })

@Composable
private fun EnergyRow(@StringRes label: Int, kwh: Double?) = ValueRow(label, kwh?.let { formatEnergy(it, locale()) })

@Composable
private fun MeasuredRow(@StringRes label: Int, value: Double?, unit: EnergyUnit) =
    ValueRow(label, value?.let { formatMeasured(it, unit, locale()) })

@Composable
private fun ValueRow(@StringRes label: Int, value: FormattedValue?) = TextRow(label, value.shownText(), value.spokenText())

@Composable
private fun TextRow(@StringRes label: Int, value: String, spoken: String = value) = LabelRow(stringResource(label), value, spoken)

@Composable
internal fun LabelRow(title: String, value: String, spoken: String) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp).clearAndSetSemantics { contentDescription = "$title, $spoken" },
        Arrangement.spacedBy(12.dp),
    ) {
        Text(title, Modifier.weight(1.4f), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, Modifier.weight(1f), fontWeight = FontWeight.Bold, textAlign = TextAlign.End)
    }
}

@Composable
private fun locale() = LocalConfiguration.current.locales[0]
