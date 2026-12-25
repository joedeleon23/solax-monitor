package com.solaxmonitor.app.ui.widget

import android.content.Context
import android.text.format.DateUtils
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.CircularProgressIndicator
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ColumnScope
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.solaxmonitor.app.MainActivity
import com.solaxmonitor.app.R
import com.solaxmonitor.app.data.api.ApiError
import com.solaxmonitor.app.data.live.LiveSnapshot
import com.solaxmonitor.app.data.live.OperatingMode
import com.solaxmonitor.app.data.live.RefreshStatus
import com.solaxmonitor.app.ui.isOldReading
import com.solaxmonitor.app.ui.isPaused
import com.solaxmonitor.app.ui.label
import kotlin.math.max

private const val PANEL_PADDING = 8f
private const val BORDER = 1f
private const val BUTTON = 48f

/** Dot, spacing and padding around the text of the mode chip. */
private const val CHIP_EXTRA = 26f
private const val TEXT_LINE = 14f

/** Below this height, times the font scale, a full header leaves too little room for the cards. */
private const val FULL_HEADER_HEIGHT = 110f

@Composable
fun WidgetPanel(state: WidgetState, rows: List<List<Metric>>) {
    val context = LocalContext.current
    val scale = context.resources.configuration.fontScale
    val size = LocalSize.current
    val width = size.width.value - 2 * (PANEL_PADDING + BORDER)
    val height = size.height.value - 2 * (PANEL_PADDING + BORDER)
    // Glance has no border, so the outer box is the border.
    Box(
        GlanceModifier.fillMaxSize().appWidgetBackground().cornerRadius(24.dp)
            .background(WidgetColors.border).padding(BORDER.dp),
    ) {
        Box(
            GlanceModifier.fillMaxSize().cornerRadius(23.dp).background(WidgetColors.panel)
                .clickable(actionStartActivity<MainActivity>()).padding(PANEL_PADDING.dp),
        ) {
            val reading = state.reading
            when {
                reading == null -> MessagePanel(state)
                height < FULL_HEADER_HEIGHT * scale -> LowPanel(reading, state.status, rows, width, height, scale)
                else -> FullPanel(reading, state.status, rows, width, height, scale)
            }
        }
    }
}

@Composable
private fun MessagePanel(state: WidgetState) {
    val context = LocalContext.current
    val message = context.getString(if (state.selected) R.string.widget_no_reading else R.string.widget_connect)
    val problem = context.problemText(state.status).takeIf { state.selected }
    Row(GlanceModifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
        Column(GlanceModifier.defaultWeight().padding(start = 6.dp)) {
            Text(message, style = TextStyle(WidgetColors.text, 14.sp, FontWeight.Medium), maxLines = 3)
            if (problem != null) Text(problem, style = smallText(WidgetColors.muted), maxLines = 2)
        }
        if (state.selected) RefreshButton(state.status.refreshing) else OpenButton()
    }
}

@Composable
private fun FullPanel(
    reading: LiveSnapshot,
    status: RefreshStatus,
    rows: List<List<Metric>>,
    width: Float,
    height: Float,
    scale: Float,
) {
    val context = LocalContext.current
    val mode = context.getString(reading.mode.label)
    val line = context.statusLine(reading, status)
    val chipWidth = textWidth(mode, scale) + CHIP_EXTRA
    // Without room for both buttons, only refresh stays: a tap on the panel opens the app as well.
    val showOpen = width >= 2 * BUTTON + 110 * scale
    val room = width - if (showOpen) 2 * BUTTON else BUTTON
    val stacked = chipWidth + GAP + textWidth(line.text, scale) > room
    val title = context.getString(R.string.note_separator) + context.getString(R.string.widget_title)
    val showTitle = !stacked && chipWidth + GAP + textWidth(line.text + title, scale) <= room
    val chipLines = if (chipWidth > room) 2 else 1
    val timeLines = if (stacked && textWidth(line.text, scale) > room) 2 else 1
    val headerHeight = max(BUTTON, ((if (stacked) chipLines + timeLines else chipLines) * TEXT_LINE + 4) * scale)

    Column(GlanceModifier.fillMaxSize()) {
        Row(
            GlanceModifier.fillMaxWidth().height(headerHeight.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (stacked) {
                Column(GlanceModifier.defaultWeight()) {
                    ModeChip(reading.mode, mode, chipLines)
                    StatusText(line.text, line, timeLines, GlanceModifier.padding(start = 6.dp))
                }
            } else {
                ModeChip(reading.mode, mode, chipLines)
                StatusText(
                    if (showTitle) line.text + title else line.text,
                    line,
                    timeLines,
                    GlanceModifier.defaultWeight().padding(start = GAP.dp),
                )
            }
            RefreshButton(status.refreshing)
            if (showOpen) OpenButton()
        }
        Cards(reading, rows, width, height - headerHeight, scale)
    }
}

/** For a height of one cell: one line of status text, and the refresh button next to the cards. */
@Composable
private fun LowPanel(
    reading: LiveSnapshot,
    status: RefreshStatus,
    rows: List<List<Metric>>,
    width: Float,
    height: Float,
    scale: Float,
) {
    val context = LocalContext.current
    val mode = context.getString(reading.mode.label)
    val line = context.statusLine(reading, status)
    val lineHeight = (TEXT_LINE + 2) * scale
    Row(GlanceModifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
        Column(GlanceModifier.defaultWeight().fillMaxHeight()) {
            Row(
                GlanceModifier.fillMaxWidth().height(lineHeight.dp).padding(start = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ModeDot(reading.mode, WidgetColors.text)
                // An old time or a problem matters more than the end of the mode name, so it comes first.
                val separator = context.getString(R.string.note_separator)
                val text = if (line.important) line.text + separator + mode else mode + separator + line.text
                StatusText(
                    text,
                    line,
                    1,
                    GlanceModifier.defaultWeight().padding(start = 4.dp),
                    context.getString(R.string.mode_description, mode) + ", " + line.description,
                )
            }
            Cards(reading, rows, width - BUTTON, height - lineHeight, scale)
        }
        RefreshButton(status.refreshing)
    }
}

private class StatusLine(val text: String, val description: String, val important: Boolean)

/** When the reading was measured, and why there is no newer one. */
private fun Context.statusLine(reading: LiveSnapshot, status: RefreshStatus): StatusLine {
    val millis = reading.measuredAtMillis ?: reading.fetchedAtMillis
    val old = isOldReading(millis, System.currentTimeMillis())
    // An old reading can stay on the home screen for days, so it needs the date as well.
    val time = if (old) {
        DateUtils.formatDateTime(this, millis, TIME or DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_NO_YEAR)
    } else {
        DateUtils.formatDateTime(this, millis, TIME)
    }
    val (shown, spoken) = when {
        old -> R.string.widget_old to R.string.reading_old
        reading.measuredAtMillis == null -> R.string.widget_received to R.string.reading_time_unknown
        else -> null to R.string.reading_measured
    }
    val problem = problemText(status)
    return StatusLine(
        text = listOfNotNull(if (shown == null) time else getString(shown, time), problem)
            .joinToString(getString(R.string.note_separator)),
        description = listOfNotNull(getString(spoken, time), problem).joinToString(),
        important = old || problem != null,
    )
}

private const val TIME = DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH

private fun Context.problemText(status: RefreshStatus): String? {
    val until = status.pausedUntilMillis
    if (until != null && isPaused(until, System.currentTimeMillis())) {
        return getString(R.string.widget_paused, DateUtils.formatDateTime(this, until, TIME))
    }
    return status.error?.shortMessage?.let { getString(it) }
}

@get:StringRes
private val ApiError.shortMessage: Int?
    get() = when (this) {
        ApiError.NotConfigured -> R.string.widget_error_not_configured
        ApiError.Offline -> R.string.widget_error_offline
        ApiError.Authentication -> R.string.widget_error_authentication
        ApiError.Permission -> R.string.widget_error_permission
        ApiError.RateLimited -> null // Shown as the pause. Once that is over, it says nothing useful.
        ApiError.Server -> R.string.widget_error_server
        ApiError.Unexpected -> R.string.widget_error_unexpected
    }

@Composable
private fun StatusText(
    text: String,
    line: StatusLine,
    maxLines: Int,
    modifier: GlanceModifier,
    description: String = line.description,
) {
    Text(
        text,
        modifier.semantics { contentDescription = description },
        if (line.important) smallText(WidgetColors.solar, FontWeight.Bold) else smallText(WidgetColors.muted),
        maxLines,
    )
}

private fun OperatingMode.isFault() = this == OperatingMode.Fault || this == OperatingMode.PermanentFault

@Composable
private fun ModeChip(mode: OperatingMode, name: String, lines: Int) {
    val (color, background) = when {
        mode.isFault() -> WidgetColors.onFault to WidgetColors.fault
        mode == OperatingMode.Normal -> WidgetColors.battery to WidgetColors.batteryTint
        mode == OperatingMode.OffGrid -> WidgetColors.solar to WidgetColors.solarTint
        else -> WidgetColors.text to WidgetColors.card
    }
    val description = LocalContext.current.getString(R.string.mode_description, name)
    Row(
        GlanceModifier.background(background).cornerRadius(12.dp).padding(horizontal = 6.dp, vertical = 2.dp)
            .semantics { contentDescription = description },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ModeDot(mode, color)
        Text(name, GlanceModifier.padding(start = 4.dp), smallText(color, FontWeight.Medium), lines)
    }
}

/** The mode is always written next to it. */
@Composable
private fun ModeDot(mode: OperatingMode, faultColor: ColorProvider) {
    if (mode.isFault()) {
        Image(
            ImageProvider(R.drawable.ic_warning),
            contentDescription = null,
            modifier = GlanceModifier.size(10.dp),
            colorFilter = ColorFilter.tint(faultColor),
        )
    } else {
        val color = when (mode) {
            OperatingMode.Normal -> WidgetColors.battery
            OperatingMode.OffGrid -> WidgetColors.solar
            else -> WidgetColors.muted
        }
        Spacer(GlanceModifier.size(8.dp).cornerRadius(4.dp).background(color))
    }
}

@Composable
private fun RefreshButton(refreshing: Boolean) {
    val description = LocalContext.current.getString(if (refreshing) R.string.refreshing else R.string.refresh)
    // Stays tappable while it shows progress, in case the app was stopped halfway through a refresh.
    RoundButton(description, actionRunCallback<RefreshAction>()) {
        if (refreshing) {
            CircularProgressIndicator(GlanceModifier.size(20.dp), WidgetColors.text)
        } else {
            ButtonIcon(R.drawable.ic_refresh)
        }
    }
}

@Composable
private fun OpenButton() {
    RoundButton(LocalContext.current.getString(R.string.widget_open), actionStartActivity<MainActivity>()) {
        ButtonIcon(R.drawable.ic_open_app)
    }
}

@Composable
private fun ButtonIcon(icon: Int) {
    Image(
        ImageProvider(icon),
        contentDescription = null,
        modifier = GlanceModifier.size(18.dp),
        colorFilter = ColorFilter.tint(WidgetColors.text),
    )
}

/** A 36 dp circle inside a 48 dp touch target. */
@Composable
private fun RoundButton(description: String, onClick: Action, content: @Composable () -> Unit) {
    Box(
        GlanceModifier.size(BUTTON.dp).clickable(onClick).semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            GlanceModifier.size(36.dp).cornerRadius(18.dp).background(WidgetColors.card),
            contentAlignment = Alignment.Center,
            content = content,
        )
    }
}

@Composable
private fun ColumnScope.Cards(
    reading: LiveSnapshot,
    rows: List<List<Metric>>,
    width: Float,
    height: Float,
    scale: Float,
) {
    val context = LocalContext.current
    val shown = arrangeCards(rows, width, height, scale)
    val cardHeight = height / shown.size - GAP
    shown.forEach { row ->
        val cards = row.map { context.cardContent(it, reading) }
        // The longest texts set the sizes for the whole row.
        val valueLength = cards.maxOf { it.value.length }
        val smallLength = cards.maxOf { maxOf(it.label.length, it.note?.length ?: 0) }
        Row(GlanceModifier.fillMaxWidth().defaultWeight().padding(top = GAP.dp)) {
            cards.forEachIndexed { index, card ->
                if (index > 0) Spacer(GlanceModifier.width(GAP.dp))
                Card(
                    card,
                    cardWidth(width, row.size),
                    cardHeight,
                    valueLength,
                    smallLength,
                    scale,
                    GlanceModifier.defaultWeight().fillMaxHeight(),
                )
            }
        }
    }
}

@Composable
private fun Card(
    card: CardContent,
    width: Float,
    height: Float,
    valueLength: Int,
    smallLength: Int,
    scale: Float,
    modifier: GlanceModifier,
) {
    val innerWidth = width - 2 * CARD_PADDING
    val innerHeight = height - 8
    val inline = height < STACKED_CARD_HEIGHT * scale
    val note = card.note?.takeIf { height >= 58 * scale && textWidth(it, scale) <= innerWidth }
    val progress = card.progress?.takeIf { height >= 54 * scale }
    val label = when {
        note == null && card.direction != null -> card.direction
        inline || textWidth(card.label, scale) > innerWidth -> card.shortLabel
        else -> card.label
    }
    // Clickable like the panel, so TalkBack can focus each card separately.
    val cardModifier = modifier.background(WidgetColors.card).cornerRadius(14.dp)
        .clickable(actionStartActivity<MainActivity>())
        .semantics { contentDescription = card.description }
        .padding(horizontal = CARD_PADDING.dp, vertical = 4.dp)

    if (inline) {
        val valueSize = valueTextSize(card.value.length, innerWidth - textWidth(label, scale) - 4, innerHeight, scale)
        Row(cardModifier, verticalAlignment = Alignment.CenterVertically) {
            Text(label, GlanceModifier.defaultWeight(), smallText(WidgetColors.muted), 1)
            Text(card.value, style = TextStyle(card.color, valueSize.sp, FontWeight.Bold), maxLines = 1)
        }
    } else {
        val smallSize = smallTextSize(smallLength, innerWidth, innerHeight, scale)
        val used = TEXT_LINE * (smallSize / SMALL_TEXT) * scale * (if (note == null) 1 else 2) + (if (progress == null) 0 else 10)
        val valueSize = valueTextSize(valueLength, innerWidth, innerHeight - used, scale)
        Column(cardModifier, verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = smallText(WidgetColors.muted, size = smallSize), maxLines = 1)
            Text(card.value, style = TextStyle(card.color, valueSize.sp, FontWeight.Bold), maxLines = 1)
            if (note != null) Text(note, style = smallText(WidgetColors.muted, size = smallSize), maxLines = 1)
            if (progress != null) {
                Spacer(GlanceModifier.height(4.dp))
                LinearProgressIndicator(
                    progress,
                    GlanceModifier.fillMaxWidth().height(6.dp),
                    card.color,
                    WidgetColors.track,
                )
            }
        }
    }
}

private fun smallText(color: ColorProvider, weight: FontWeight = FontWeight.Normal, size: Float = SMALL_TEXT) =
    TextStyle(color, size.sp, weight)
