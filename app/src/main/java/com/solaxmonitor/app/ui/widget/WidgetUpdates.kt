package com.solaxmonitor.app.ui.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import androidx.annotation.Keep
import androidx.glance.GlanceId
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.updateAll
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.solaxmonitor.app.data.live.LiveRepository
import com.solaxmonitor.app.data.live.LiveSnapshot
import com.solaxmonitor.app.data.live.RefreshStatus
import com.solaxmonitor.app.ui.OLD_AFTER_MILLIS
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.retryWhen

/** [selected] is false without credentials, and until a plant and inverter are chosen. */
data class WidgetState(val selected: Boolean, val reading: LiveSnapshot?, val status: RefreshStatus)

@EntryPoint
@InstallIn(SingletonComponent::class)
interface WidgetEntryPoint {
    fun liveRepository(): LiveRepository
}

fun liveRepository(context: Context): LiveRepository =
    EntryPointAccessors.fromApplication(context.applicationContext, WidgetEntryPoint::class.java).liveRepository()

fun widgetStates(live: LiveRepository): Flow<WidgetState> =
    combine(live.selection, live.snapshot, live.status, live.waitingForOwner) { selection, reading, status, waiting ->
        WidgetState(selection != null && !waiting, reading.takeUnless { waiting }, status)
    }.distinctUntilChanged()

/**
 * Runs for as long as the app process lives. The first state counts too: the process may have ended
 * after the credentials were removed, but before the widgets were cleared.
 */
suspend fun keepWidgetsUpdated(context: Context, live: LiveRepository) {
    widgetStates(live)
        .retryWhen { cause, _ -> (cause is IOException).also { if (it) delay(STORAGE_RETRY_MILLIS) } }
        .collect { state ->
            if (anyWidgetPlaced(context)) {
                updateWidgets(context)
                state.reading?.let { redrawWhenOld(context, it.measuredAtMillis ?: it.fetchedAtMillis) }
            }
        }
}

private suspend fun updateWidgets(context: Context) {
    LargeWidget().updateAll(context)
    MediumWidget().updateAll(context)
    SmallWidget().updateAll(context)
}

private fun anyWidgetPlaced(context: Context): Boolean {
    val manager = AppWidgetManager.getInstance(context)
    return listOf(LargeWidgetReceiver::class.java, MediumWidgetReceiver::class.java, SmallWidgetReceiver::class.java)
        .any { manager.getAppWidgetIds(ComponentName(context, it)).isNotEmpty() }
}

/** Safe to call again: work that is already planned stays as it is. */
fun startWidgetWork(context: Context) {
    val request = PeriodicWorkRequestBuilder<WidgetRefreshWorker>(15, TimeUnit.MINUTES)
        .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
        .build()
    WorkManager.getInstance(context)
        .enqueueUniquePeriodicWork(PERIODIC_WORK, ExistingPeriodicWorkPolicy.KEEP, request)
}

/** Call after a widget kind has lost its last widget. */
fun stopWidgetWorkIfUnused(context: Context) {
    if (anyWidgetPlaced(context)) return
    WorkManager.getInstance(context).run {
        cancelUniqueWork(PERIODIC_WORK)
        cancelUniqueWork(REDRAW_WORK)
        cancelUniqueWork(REFRESH_WORK)
    }
}

/** Offline, no new reading arrives to redraw the widgets, so the "old" mark needs its own redraw. */
private fun redrawWhenOld(context: Context, readingMillis: Long) {
    val delayMillis = readingMillis + OLD_AFTER_MILLIS + REDRAW_MARGIN_MILLIS - System.currentTimeMillis()
    if (delayMillis <= 0) return
    val request = OneTimeWorkRequestBuilder<WidgetRedrawWorker>()
        .setInitialDelay(delayMillis, TimeUnit.MILLISECONDS)
        .build()
    WorkManager.getInstance(context).enqueueUniqueWork(REDRAW_WORK, ExistingWorkPolicy.REPLACE, request)
}

class WidgetRefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val live = liveRepository(applicationContext)
        // Without a choice there is nothing to show, and the widget already asks the owner to open the app.
        if (widgetStates(live).first().selected) {
            live.refresh()
            // The collector does this too, but the process may be frozen soon after this worker ends.
            updateWidgets(applicationContext)
        }
        return Result.success()
    }
}

class WidgetRedrawWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        updateWidgets(applicationContext)
        return Result.success()
    }
}

/**
 * Uses a worker, because a refresh can take longer than a tap may keep the app running. It has no network
 * constraint, so a tap while offline shows "Offline" instead of nothing.
 */
@Keep // Glance creates it by name.
class RefreshAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val request = OneTimeWorkRequestBuilder<WidgetRefreshWorker>()
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(REFRESH_WORK, ExistingWorkPolicy.KEEP, request)
    }
}

private const val PERIODIC_WORK = "widget-periodic-refresh"
private const val REFRESH_WORK = "widget-refresh"
private const val REDRAW_WORK = "widget-redraw"
private const val REDRAW_MARGIN_MILLIS = 5_000L
private const val STORAGE_RETRY_MILLIS = 30_000L
