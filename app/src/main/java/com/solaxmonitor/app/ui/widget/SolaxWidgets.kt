package com.solaxmonitor.app.ui.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.glance.GlanceId
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.provideContent
import kotlinx.coroutines.flow.first

/** [rows] is the arrangement at full size. Smaller sizes rewrap it. */
abstract class SolaxWidget(private val rows: List<List<Metric>>) : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val states = widgetStates(liveRepository(context))
        val first = states.first()
        provideContent {
            val state by states.collectAsState(first)
            WidgetPanel(state, rows)
        }
    }
}

class LargeWidget : SolaxWidget(
    listOf(
        listOf(Metric.Pv, Metric.BatteryCharge, Metric.Load),
        listOf(Metric.Grid, Metric.BatteryPower, Metric.AcPower, Metric.Today),
    ),
)

class MediumWidget : SolaxWidget(
    listOf(listOf(Metric.Pv, Metric.BatteryCharge), listOf(Metric.Load, Metric.Grid)),
)

class SmallWidget : SolaxWidget(listOf(listOf(Metric.Pv, Metric.BatteryCharge)))

abstract class SolaxWidgetReceiver(override val glanceAppWidget: GlanceAppWidget) : GlanceAppWidgetReceiver() {
    // Also called right after the first widget is placed, after an app update and after a restart.
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        startWidgetWork(context)
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        stopWidgetWorkIfUnused(context)
    }
}

class LargeWidgetReceiver : SolaxWidgetReceiver(LargeWidget())

class MediumWidgetReceiver : SolaxWidgetReceiver(MediumWidget())

class SmallWidgetReceiver : SolaxWidgetReceiver(SmallWidget())
