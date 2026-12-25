package com.solaxmonitor.app.ui.dashboard

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.solaxmonitor.app.R
import com.solaxmonitor.app.data.api.ApiError
import com.solaxmonitor.app.data.live.LiveDetails
import com.solaxmonitor.app.data.live.LiveSnapshot
import com.solaxmonitor.app.data.live.OperatingMode
import com.solaxmonitor.app.data.live.RefreshStatus
import com.solaxmonitor.app.data.live.WorkMode
import com.solaxmonitor.app.data.live.canSplit
import com.solaxmonitor.app.data.live.energyFlows
import com.solaxmonitor.app.ui.LoadingScreen
import com.solaxmonitor.app.ui.formatEnergy
import com.solaxmonitor.app.ui.isOldReading
import com.solaxmonitor.app.ui.isPaused
import com.solaxmonitor.app.ui.label
import com.solaxmonitor.app.ui.message
import com.solaxmonitor.app.ui.shownText
import com.solaxmonitor.app.ui.spokenText
import com.solaxmonitor.app.ui.theme.SolaxMonitorTheme
import com.solaxmonitor.app.ui.theme.energyColors
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val CLOCK_TICK_MILLIS = 10_000L

@Composable
fun DashboardScreen(
    onReplaceCredentials: () -> Unit,
    onChooseInverter: () -> Unit,
    onOpen: (EnergyPart) -> Unit,
    viewModel: DashboardViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val now = refreshWhileVisible(viewModel)
    when (val current = state) {
        null -> LoadingScreen()
        else -> DashboardContent(current, now, viewModel::refresh, onReplaceCredentials, onChooseInverter, onOpen)
    }
}

/** Keeps the reading up to date while the screen is visible, and returns the time for "old reading" and pauses. */
@Composable
internal fun refreshWhileVisible(viewModel: DashboardViewModel): Long {
    val lifecycleOwner = LocalLifecycleOwner.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(viewModel, lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            launch {
                while (true) {
                    now = System.currentTimeMillis()
                    delay(CLOCK_TICK_MILLIS)
                }
            }
            viewModel.autoRefresh()
        }
    }
    return now
}

@Composable
private fun DashboardContent(
    state: DashboardState,
    now: Long,
    onRefresh: () -> Unit,
    onReplaceCredentials: () -> Unit,
    onChooseInverter: () -> Unit,
    onOpen: (EnergyPart) -> Unit,
) = BoxWithConstraints {
    val refreshing = state.status.refreshing
    // Large text does not fit side by side. Then everything goes below each other.
    val narrow = maxWidth / LocalDensity.current.fontScale < 340.dp
    Column(Modifier.fillMaxSize()) {
        // Outside the scrolling part, so the mode stays visible.
        DashboardHeader(state.reading, state.settings.workMode, narrow)
        val refreshingText = stringResource(R.string.refreshing)
        // Keeps its height, so the content does not jump when a refresh starts or ends.
        Box(Modifier.fillMaxWidth().height(4.dp)) {
            if (refreshing) {
                LinearProgressIndicator(Modifier.fillMaxWidth().semantics { contentDescription = refreshingText })
            }
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            StatusBanner(state, now, onReplaceCredentials, onChooseInverter)
            val reading = state.reading
            if (reading != null) {
                // The header already shows the time of a recent reading.
                val old = isOldReading(reading.measuredAtMillis, now)
                if (reading.measuredAtMillis == null || old) ReadingTime(reading, now)
                val batteryFirst = state.settings.batteryFirst
                val flows = remember(reading, batteryFirst) { energyFlows(reading, batteryFirst) }
                // Moving light would suggest that an old reading, or one of unknown age, is happening now.
                val current = reading.measuredAtMillis != null && !old
                EnergyFlow(reading, flows, moving = state.settings.liveFlow && current, narrow, onOpen)
                FlowList(flows, canSplit(reading))
            }
            OutlinedButton(
                onRefresh,
                Modifier.fillMaxWidth().heightIn(min = 48.dp),
                enabled = !refreshing && !isPaused(state.status.pausedUntilMillis, now),
            ) { Text(stringResource(R.string.refresh)) }
            if (reading != null) DailyEnergy(reading, state.homeKwhToday, narrow)
        }
    }
}

/** Time of the reading, mode and work mode, in the same places as on the inverter's own screen. */
@Composable
private fun DashboardHeader(reading: LiveSnapshot?, ownWorkMode: WorkMode?, narrow: Boolean) {
    val padding = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
    val mode = reading?.mode ?: OperatingMode.Unknown
    if (narrow) {
        Column(padding, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            HeaderTime(reading, Modifier)
            ModeChip(mode)
            HeaderWorkMode(reading, ownWorkMode, TextAlign.Start, Modifier)
        }
    } else {
        Row(padding, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            HeaderTime(reading, Modifier.weight(1f))
            ModeChip(mode)
            HeaderWorkMode(reading, ownWorkMode, TextAlign.End, Modifier.weight(1f))
        }
    }
}

@Composable
private fun HeaderTime(reading: LiveSnapshot?, modifier: Modifier) {
    val dateFormat = remember { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withZone(ZoneId.systemDefault()) }
    val timeFormat = remember { DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withZone(ZoneId.systemDefault()) }
    val time = reading?.measuredAtMillis?.let(Instant::ofEpochMilli)
    val description = if (time == null) {
        stringResource(R.string.value_none_description)
    } else {
        stringResource(R.string.reading_measured, "${dateFormat.format(time)}, ${timeFormat.format(time)}")
    }
    Column(modifier.clearAndSetSemantics { contentDescription = description }) {
        Text(
            time?.let(dateFormat::format) ?: stringResource(R.string.value_none),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (time != null) Text(timeFormat.format(time), style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun HeaderWorkMode(reading: LiveSnapshot?, ownWorkMode: WorkMode?, align: TextAlign, modifier: Modifier) {
    val reported = reading?.details?.workMode
    Column(modifier.semantics(mergeDescendants = true) {}) {
        Text(
            stringResource(if (reported == null && ownWorkMode != null) R.string.work_mode_owner else R.string.work_mode),
            Modifier.fillMaxWidth(),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = align,
        )
        Text(
            stringResource((reported ?: ownWorkMode)?.label ?: R.string.work_mode_unknown),
            Modifier.fillMaxWidth(),
            style = MaterialTheme.typography.titleMedium,
            textAlign = align,
        )
    }
}
@Composable
internal fun ModeChip(mode: OperatingMode) {
    val fault = mode == OperatingMode.Fault || mode == OperatingMode.PermanentFault
    val name = stringResource(mode.label)
    val description = stringResource(R.string.mode_description, name)
    Surface(
        Modifier.clearAndSetSemantics { contentDescription = description },
        shape = RoundedCornerShape(20.dp),
        color = if (fault) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (fault) {
                WarningIcon()
            } else {
                val dot = when (mode) {
                    OperatingMode.Normal -> MaterialTheme.energyColors.battery
                    OperatingMode.OffGrid -> MaterialTheme.energyColors.solar
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
                Box(Modifier.size(10.dp).background(dot, CircleShape))
            }
            Text(name, style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** The text next to it carries the meaning, so TalkBack skips the icon. */
@Composable
private fun WarningIcon() {
    Icon(painterResource(R.drawable.ic_warning), contentDescription = null, Modifier.size(20.dp))
}

@Composable
internal fun StatusBanner(
    state: DashboardState,
    now: Long,
    onReplaceCredentials: () -> Unit,
    onChooseInverter: () -> Unit,
) {
    val status = state.status
    val paused = isPaused(status.pausedUntilMillis, now)
    // Once the pause is over, a rate-limit error no longer says anything useful.
    val error = status.error.takeUnless { it == ApiError.RateLimited && !paused }
    val problem = paused || error != null
    val message = when {
        paused -> {
            val timeFormat = remember {
                DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withZone(ZoneId.systemDefault())
            }
            stringResource(
                R.string.rate_limited_until,
                timeFormat.format(Instant.ofEpochMilli(status.pausedUntilMillis ?: now)),
            )
        }
        error != null -> stringResource(error.message)
        status.needsSelection -> stringResource(R.string.selection_needed)
        state.reading != null -> null
        status.refreshing -> stringResource(R.string.reading_first)
        else -> stringResource(R.string.reading_none)
    }

    // Stays in the layout even without a message, so TalkBack announces every new one.
    Box(Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
        if (message != null) {
            Surface(
                Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = if (problem) {
                    MaterialTheme.colorScheme.errorContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                },
            ) {
                Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (problem) WarningIcon()
                    Text(message, Modifier.weight(1f))
                }
            }
        }
    }
    val buttonModifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
    if (error == ApiError.Authentication || error == ApiError.NotConfigured) {
        Button(onReplaceCredentials, buttonModifier) { Text(stringResource(R.string.settings_replace)) }
    } else if (status.needsSelection && !problem) {
        Button(onChooseInverter, buttonModifier) { Text(stringResource(R.string.selection_choose)) }
    }
}

@Composable
internal fun ReadingTime(reading: LiveSnapshot, now: Long) {
    val timeFormat = remember {
        DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withZone(ZoneId.systemDefault())
    }
    val old = isOldReading(reading.measuredAtMillis, now)
    val text = when {
        reading.measuredAtMillis == null -> R.string.reading_time_unknown
        old -> R.string.reading_old
        else -> R.string.reading_measured
    }
    val time = timeFormat.format(Instant.ofEpochMilli(reading.measuredAtMillis ?: reading.fetchedAtMillis))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (old) WarningIcon()
        Text(
            stringResource(text, time),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (old) FontWeight.Bold else null,
            color = if (old) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun DailyEnergy(reading: LiveSnapshot, homeKwh: Double?, narrow: Boolean) {
    val colors = MaterialTheme.energyColors
    val neutral = MaterialTheme.colorScheme.onSurface
    val totals = reading.details.energy
    Text(
        stringResource(R.string.daily_title),
        Modifier.padding(top = 8.dp).semantics { heading() },
        style = MaterialTheme.typography.titleLarge,
    )
    CardPair(
        narrow,
        { EnergyCard(R.string.daily_solar, reading.dailyYieldKwh, colors.solar, it) },
        { EnergyCard(R.string.daily_home, homeKwh, colors.load, it, R.string.metric_calculated) },
    )
    CardPair(
        narrow,
        { EnergyCard(R.string.daily_charged, totals?.chargedToday, colors.battery, it) },
        { EnergyCard(R.string.daily_discharged, totals?.dischargedToday, colors.battery, it) },
    )
    CardPair(
        narrow,
        { EnergyCard(R.string.daily_imported, totals?.importedToday, neutral, it) },
        { EnergyCard(R.string.daily_exported, totals?.exportedToday, colors.battery, it) },
    )
}
@Composable
private fun CardPair(
    stacked: Boolean,
    first: @Composable (Modifier) -> Unit,
    second: @Composable (Modifier) -> Unit,
) {
    if (stacked) {
        first(Modifier)
        second(Modifier)
    } else {
        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val half = Modifier.weight(1f).fillMaxHeight()
            first(half)
            second(half)
        }
    }
}

@Composable
private fun EnergyCard(
    @StringRes label: Int,
    kwh: Double?,
    color: Color,
    modifier: Modifier,
    @StringRes note: Int? = null,
) {
    val value = kwh?.let { formatEnergy(it, LocalConfiguration.current.locales[0]) }
    val title = stringResource(label)
    val noteText = note?.let { stringResource(it) }
    val description = listOfNotNull(title, value.spokenText(), noteText).joinToString()
    Surface(
        modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = description },
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value.shownText(), color = color, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            if (noteText != null) Text(noteText, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Preview
@Preview(fontScale = 2f)
@Composable
private fun DashboardPreview() {
    val reading = LiveSnapshot(
        mode = OperatingMode.OffGrid,
        pvWatts = 1_234.0,
        loadWatts = 512.0,
        gridWatts = 0.0,
        batteryWatts = 640.0,
        batteryPercent = 64.0,
        dailyYieldKwh = 5.2,
        totalYieldKwh = null,
        measuredAtMillis = 0,
        fetchedAtMillis = 0,
        acWatts = 512.0,
        details = LiveDetails(pvCapacityKwp = 5.0),
    )
    SolaxMonitorTheme(darkTheme = true) {
        Surface { DashboardContent(DashboardState(reading, RefreshStatus(error = ApiError.Offline)), 0, {}, {}, {}, {}) }
    }
}
