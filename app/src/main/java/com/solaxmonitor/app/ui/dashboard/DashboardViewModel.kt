package com.solaxmonitor.app.ui.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.solaxmonitor.app.data.DisplaySettings
import com.solaxmonitor.app.data.DisplaySettingsStore
import com.solaxmonitor.app.data.history.HistoryRepository
import com.solaxmonitor.app.data.live.LiveRepository
import com.solaxmonitor.app.data.live.LiveSnapshot
import com.solaxmonitor.app.data.live.RefreshStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class DashboardState(
    val reading: LiveSnapshot?,
    val status: RefreshStatus,
    /** Added up from today's history. Null until that has been read. */
    val homeKwhToday: Double? = null,
    val settings: DisplaySettings = DisplaySettings(),
)

@HiltViewModel
class DashboardViewModel @Inject constructor(
    private val live: LiveRepository,
    private val history: HistoryRepository,
    private val display: DisplaySettingsStore,
) : ViewModel() {
    /** Null until storage has been read. */
    val state: StateFlow<DashboardState?> =
        combine(live.snapshot, live.status, history.homeKwhToday, display.settings, ::DashboardState)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun refresh() {
        viewModelScope.launch { live.refresh() }
    }

    /** Runs until the caller cancels it, which the screen does as soon as it is no longer visible. */
    suspend fun autoRefresh(): Unit = coroutineScope {
        launch { live.snapshot.collect { if (it != null) history.updateHomeToday() } }
        launch {
            display.settings.collectLatest { if (it.liveFlow) live.watchForNewReading(it.checkSeconds * 1_000L) }
        }
        // Without a reading, for example after new credentials, do not wait out the five minutes since the last attempt.
        if (live.snapshot.first() == null) live.refresh()
        live.autoRefresh()
    }
}
