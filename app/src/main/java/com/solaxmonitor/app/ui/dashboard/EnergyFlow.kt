package com.solaxmonitor.app.ui.dashboard

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.coerceAtMost
import androidx.compose.ui.unit.dp
import com.solaxmonitor.app.R
import com.solaxmonitor.app.data.live.FlowPath
import com.solaxmonitor.app.data.live.LiveSnapshot
import com.solaxmonitor.app.data.live.OperatingMode
import com.solaxmonitor.app.ui.GridDirection
import com.solaxmonitor.app.ui.batteryDirection
import com.solaxmonitor.app.ui.formatPercent
import com.solaxmonitor.app.ui.formatPower
import com.solaxmonitor.app.ui.gridDirection
import com.solaxmonitor.app.ui.isInverterInput
import com.solaxmonitor.app.ui.label
import com.solaxmonitor.app.ui.shownText
import com.solaxmonitor.app.ui.spokenText
import com.solaxmonitor.app.ui.theme.energyColors

/** What the owner can tap in the diagram. Each one has its own details. */
enum class EnergyPart(@StringRes val label: Int, @DrawableRes val icon: Int) {
    Solar(R.string.part_solar, R.drawable.ic_solar),
    Grid(R.string.part_grid, R.drawable.ic_grid),
    Battery(R.string.part_battery, R.drawable.ic_battery),
    Home(R.string.part_home, R.drawable.ic_home),
    Inverter(R.string.part_inverter, R.drawable.ic_inverter),
}

private class Node(
    val part: EnergyPart,
    val value: String,
    val spoken: String,
    val color: Color,
    /** Says the direction in words. */
    val note: String? = null,
    val percent: String? = null,
)

/** Solar above, battery and grid at the sides, home below, with light running along every line that carries power. */
@Composable
fun EnergyFlow(
    reading: LiveSnapshot,
    flows: Map<FlowPath, Double>,
    moving: Boolean,
    narrow: Boolean,
    onOpen: (EnergyPart) -> Unit,
) {
    val solar = solarNode(reading)
    val grid = gridNode(reading)
    val battery = batteryNode(reading)
    val home = homeNode(reading)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (narrow) {
            listOf(solar, battery, grid, home).forEach { NodeRow(it, onOpen) }
        } else {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val node = (maxWidth * 0.31f).coerceAtMost(124.dp)
                Box(Modifier.fillMaxWidth().height(node * 3 + LINE_GAP * 2)) {
                    FlowLines(flows, moving, node, Modifier.fillMaxSize())
                    NodeTile(solar, onOpen, Modifier.size(node).align(Alignment.TopCenter))
                    NodeTile(battery, onOpen, Modifier.size(node).align(Alignment.CenterStart))
                    NodeTile(grid, onOpen, Modifier.size(node).align(Alignment.CenterEnd))
                    NodeTile(home, onOpen, Modifier.size(node).align(Alignment.BottomCenter))
                }
            }
        }
        NodeRow(inverterNode(reading), onOpen)
    }
}

/** The same paths in words. TalkBack and people who turn the animation off get everything from here. */
@Composable
fun FlowList(flows: Map<FlowPath, Double>, complete: Boolean) {
    DetailCard(stringResource(R.string.flow_title)) {
        flows.forEach { (path, watts) ->
            val value = formatPower(watts, locale())
            val name = stringResource(R.string.flow_path, stringResource(path.source.label), stringResource(path.target.label))
            LabelRow(name, value.shownText(), value.spokenText())
        }
        Text(
            stringResource(
                when {
                    flows.isNotEmpty() -> R.string.flow_note
                    complete -> R.string.flow_none
                    else -> R.string.flow_unknown
                },
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

val FlowPath.source: EnergyPart
    get() = when (this) {
        FlowPath.SolarToHome, FlowPath.SolarToBattery, FlowPath.SolarToGrid -> EnergyPart.Solar
        FlowPath.BatteryToHome, FlowPath.BatteryToGrid -> EnergyPart.Battery
        FlowPath.GridToHome, FlowPath.GridToBattery -> EnergyPart.Grid
    }

val FlowPath.target: EnergyPart
    get() = when (this) {
        FlowPath.SolarToHome, FlowPath.BatteryToHome, FlowPath.GridToHome -> EnergyPart.Home
        FlowPath.SolarToBattery, FlowPath.GridToBattery -> EnergyPart.Battery
        FlowPath.SolarToGrid, FlowPath.BatteryToGrid -> EnergyPart.Grid
    }

@Composable
private fun solarNode(reading: LiveSnapshot): Node {
    val value = reading.pvWatts?.let { formatPower(it, locale()) }
    return Node(
        EnergyPart.Solar, value.shownText(), value.spokenText(), MaterialTheme.energyColors.solar,
    )
}

/** Part of the installed PV size that is being delivered now, from 0 to 1. */
fun pvShare(reading: LiveSnapshot): Float? {
    val capacity = reading.details.pvCapacityKwp?.takeIf { it > 0 } ?: return null
    return reading.pvWatts?.let { (it / 1_000 / capacity).toFloat().coerceIn(0f, 1f) }
}

@Composable
private fun gridNode(reading: LiveSnapshot): Node {
    if (reading.mode == OperatingMode.OffGrid) {
        val offGrid = stringResource(R.string.grid_off_grid)
        return Node(EnergyPart.Grid, offGrid, offGrid, MaterialTheme.colorScheme.onSurfaceVariant)
    }
    val value = reading.gridWatts?.let { formatPower(it, locale()) }
    val direction = reading.gridWatts?.let(::gridDirection)
    return Node(
        EnergyPart.Grid, value.shownText(), value.spokenText(),
        if (direction == GridDirection.Export) MaterialTheme.energyColors.battery else MaterialTheme.colorScheme.onSurface,
        note = direction?.let { stringResource(it.label) },
    )
}

@Composable
private fun batteryNode(reading: LiveSnapshot): Node {
    val value = reading.batteryWatts?.let { formatPower(it, locale()) }
    val percent = reading.batteryPercent?.let { formatPercent(it, locale()) }
    val direction = reading.batteryWatts?.let(::batteryDirection)
    return Node(
        EnergyPart.Battery, value.shownText(), "${percent.spokenText()}, ${value.spokenText()}",
        MaterialTheme.energyColors.battery,
        note = direction?.let { stringResource(it.label) },
        percent = percent.shownText(),
    )
}

@Composable
private fun homeNode(reading: LiveSnapshot): Node {
    val value = reading.loadWatts?.let { formatPower(it, locale()) }
    return Node(
        EnergyPart.Home, value.shownText(), value.spokenText(), MaterialTheme.energyColors.load,
        note = stringResource(R.string.metric_calculated),
    )
}

@Composable
private fun inverterNode(reading: LiveSnapshot): Node {
    val value = reading.acWatts?.let { formatPower(it, locale()) }
    return Node(
        EnergyPart.Inverter, value.shownText(), value.spokenText(), MaterialTheme.colorScheme.onSurface,
        note = reading.acWatts?.let { stringResource(if (isInverterInput(it)) R.string.ac_flow_input else R.string.ac_flow_output) },
    )
}

@Composable
private fun locale() = LocalConfiguration.current.locales[0]

/** TalkBack reads one sentence for the whole button, so the texts and the icon inside stay silent. */
@Composable
private fun NodeButton(node: Node, onOpen: (EnergyPart) -> Unit, modifier: Modifier, content: @Composable () -> Unit) {
    val description = listOfNotNull(stringResource(node.part.label), node.spoken, node.note).joinToString()
    val open = stringResource(R.string.part_open)
    Surface(
        onClick = { onOpen(node.part) },
        modifier.semantics {
            contentDescription = description
            onClick(open) { onOpen(node.part); true }
        },
        shape = RoundedCornerShape(16.dp),
        color = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) { Box(Modifier.clearAndSetSemantics {}, contentAlignment = Alignment.Center) { content() } }
}

@Composable
private fun NodeTile(node: Node, onOpen: (EnergyPart) -> Unit, modifier: Modifier) {
    Surface(
        modifier,
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(3.dp, node.color.copy(alpha = 0.55f)),
    ) {
        NodeButton(node, onOpen, Modifier.fillMaxSize()) {
            Column(Modifier.padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(stringResource(node.part.label), style = MaterialTheme.typography.labelMedium)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(painterResource(node.part.icon), contentDescription = null, Modifier.size(28.dp), tint = node.color)
                    node.percent?.let {
                        Text(it, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    }
                }
                Text(
                    node.value, color = node.color, style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold, maxLines = 1,
                )
                node.note?.let {
                    Text(
                        it, style = MaterialTheme.typography.labelMedium, maxLines = 1,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun NodeValue(node: Node) {
    Text(node.value, color = node.color, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
    node.note?.let {
        Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Used instead of the diagram when large text would not fit next to it. */
@Composable
private fun NodeRow(node: Node, onOpen: (EnergyPart) -> Unit) {
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        NodeButton(node, onOpen, Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(painterResource(node.part.icon), contentDescription = null, Modifier.size(36.dp), tint = node.color)
                Column(Modifier.weight(1f)) {
                    Text(stringResource(node.part.label), style = MaterialTheme.typography.labelLarge)
                    node.percent?.let { Text(it, style = MaterialTheme.typography.titleLarge, color = node.color) }
                    NodeValue(node)
                }
            }
        }
    }
}

internal val LINE_GAP = 52.dp
