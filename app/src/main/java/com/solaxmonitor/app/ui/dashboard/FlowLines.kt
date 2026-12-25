package com.solaxmonitor.app.ui.dashboard

import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.solaxmonitor.app.data.live.FlowPath
import com.solaxmonitor.app.ui.theme.energyColors
import kotlin.math.sqrt

/**
 * Draws a line between every two parts. Lines with power are coloured by their source, and light runs along them
 * from source to target. Without movement, an arrow shows the direction instead.
 */
@Composable
internal fun FlowLines(flows: Map<FlowPath, Double>, moving: Boolean, node: Dp, modifier: Modifier) {
    val idle = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
    val colors = mapOf(
        EnergyPart.Solar to MaterialTheme.energyColors.solar,
        EnergyPart.Battery to MaterialTheme.energyColors.battery,
        EnergyPart.Grid to MaterialTheme.colorScheme.onSurface,
    )
    val seconds = remember { mutableFloatStateOf(0f) }
    var phoneAllowsMotion by remember { mutableStateOf(true) }
    val animate = moving && flows.isNotEmpty()
    LaunchedEffect(animate) {
        if (!animate) return@LaunchedEffect
        // Zero means the owner removed animations in Android's accessibility settings.
        phoneAllowsMotion = coroutineContext[MotionDurationScale]?.scaleFactor != 0f
        if (!phoneAllowsMotion) return@LaunchedEffect
        val start = withFrameNanos { it }
        // The time is read only while drawing, so a frame redraws the lines and nothing else.
        while (true) withFrameNanos { seconds.floatValue = (it - start) / 1e9f }
    }
    Spacer(
        modifier.drawWithCache {
            val lines = FlowPath.entries.associateWith { linePath(it, size, node.toPx()) }
            val active = flows.map { (path, watts) ->
                ActiveLine(lines.getValue(path), colors.getValue(path.source), watts)
            }
            onDrawBehind {
                lines.values.forEach { drawPath(it, idle, style = Stroke(2.dp.toPx())) }
                active.forEach {
                    drawPath(it.path, it.color.copy(alpha = 0.5f), style = Stroke(2.5.dp.toPx()))
                    if (animate && phoneAllowsMotion) light(it, seconds.floatValue) else arrow(it)
                }
            }
        },
    )
}

private class ActiveLine(val path: Path, val color: Color, val watts: Double) {
    val measure = PathMeasure().apply { setPath(path, forceClosed = false) }
    val piece = Path()
}

/** Seconds for light to cross a line of normal length. More power is faster, as in power-flow-card-plus. */
fun crossingSeconds(watts: Double): Float =
    (SLOWEST - (SLOWEST - FASTEST) * (watts / FASTEST_FROM_WATTS).coerceIn(0.0, 1.0)).toFloat()

private const val SLOWEST = 4.0
private const val FASTEST = 1.2
private const val FASTEST_FROM_WATTS = 3_000.0

/** Two lights per line, each with a tail that fades out behind it. */
private fun DrawScope.light(line: ActiveLine, seconds: Float) {
    val length = line.measure.length
    val tail = 26.dp.toPx()
    val crossing = crossingSeconds(line.watts) * sqrt(length / 175.dp.toPx())
    repeat(2) { number ->
        val head = (seconds / crossing + number / 2f) % 1f * (length + tail)
        repeat(TAIL_STEPS) { step ->
            val from = (head - tail * (TAIL_STEPS - step) / TAIL_STEPS).coerceIn(0f, length)
            val to = (head - tail * (TAIL_STEPS - step - 1) / TAIL_STEPS).coerceIn(0f, length)
            if (to > from) {
                line.piece.rewind()
                line.measure.getSegment(from, to, line.piece, startWithMoveTo = true)
                val strength = (step + 1f) / TAIL_STEPS
                drawPath(
                    line.piece, line.color.copy(alpha = strength),
                    style = Stroke((2.5f + 3.5f * strength).dp.toPx(), cap = StrokeCap.Round),
                )
            }
        }
        if (head <= length) drawCircle(line.color, 4.5.dp.toPx(), line.measure.getPosition(head))
    }
}

private const val TAIL_STEPS = 6

private fun DrawScope.arrow(line: ActiveLine) {
    val middle = line.measure.length / 2
    val at = line.measure.getPosition(middle)
    val ahead = line.measure.getTangent(middle) * 8.dp.toPx()
    val arrow = Path().apply {
        moveTo(at.x + ahead.x, at.y + ahead.y)
        lineTo(at.x - ahead.x - ahead.y, at.y - ahead.y + ahead.x)
        lineTo(at.x - ahead.x + ahead.y, at.y - ahead.y - ahead.x)
        close()
    }
    drawPath(arrow, line.color)
}

/** From source to target. The parts are squares of [node] pixels: above, left, right and below. */
private fun linePath(path: FlowPath, size: Size, node: Float) = Path().apply {
    val x = size.width / 2
    val y = size.height / 2
    val side = node * 0.24f
    val right = size.width - node
    val bottom = size.height - node
    val round = side
    when (path) {
        FlowPath.SolarToHome -> { moveTo(x, node); lineTo(x, bottom) }
        FlowPath.SolarToBattery -> {
            moveTo(x - side, node); lineTo(x - side, y - side - round)
            quadraticTo(x - side, y - side, x - side - round, y - side); lineTo(node, y - side)
        }
        FlowPath.SolarToGrid -> {
            moveTo(x + side, node); lineTo(x + side, y - side - round)
            quadraticTo(x + side, y - side, x + side + round, y - side); lineTo(right, y - side)
        }
        FlowPath.BatteryToHome -> {
            moveTo(node, y + side); lineTo(x - side - round, y + side)
            quadraticTo(x - side, y + side, x - side, y + side + round); lineTo(x - side, bottom)
        }
        FlowPath.GridToHome -> {
            moveTo(right, y + side); lineTo(x + side + round, y + side)
            quadraticTo(x + side, y + side, x + side, y + side + round); lineTo(x + side, bottom)
        }
        FlowPath.GridToBattery -> { moveTo(right, y); lineTo(node, y) }
        FlowPath.BatteryToGrid -> { moveTo(node, y); lineTo(right, y) }
    }
}
