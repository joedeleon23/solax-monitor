package com.solaxmonitor.app.ui.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.solaxmonitor.app.data.api.ApiError
import com.solaxmonitor.app.data.api.ApiResult
import com.solaxmonitor.app.data.history.EnergyBar
import com.solaxmonitor.app.data.history.HistoryRepository
import com.solaxmonitor.app.data.history.PowerPoint
import com.solaxmonitor.app.data.live.LiveRepository
import com.solaxmonitor.app.data.live.Selection
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface HistoryData {
    data class Power(val points: List<PowerPoint>) : HistoryData
    data class Energy(val bars: List<EnergyBar>) : HistoryData
}

data class HistoryState(
    val type: PeriodType,
    val date: LocalDate,
    val isCurrent: Boolean,
    val loading: Boolean = true,
    val needsInverter: Boolean = false,
    /** Always belongs to [type] and [date]. It stays visible while the same period is refreshed. */
    val data: HistoryData? = null,
    val error: ApiError? = null,
)

@HiltViewModel
class HistoryViewModel @Inject constructor(
    private val history: HistoryRepository,
    live: LiveRepository,
    private val clock: Clock,
) : ViewModel() {
    /** [attempt] only makes a repeated request for the same period count as a new one. */
    private data class Request(val type: PeriodType, val date: LocalDate, val attempt: Int = 0)

    private val requests = MutableStateFlow(Request(PeriodType.Day, today()))
    private val mutableState = MutableStateFlow(HistoryState(PeriodType.Day, requests.value.date, isCurrent = true))
    private var shownSelection: Selection? = null

    val state: StateFlow<HistoryState> = mutableState.asStateFlow()

    init {
        viewModelScope.launch {
            // collectLatest cancels the running request as soon as the period or the inverter changes.
            combine(live.selection, requests, ::Pair).collectLatest { (selection, request) -> load(selection, request) }
        }
    }

    fun setType(type: PeriodType) = requests.update { it.copy(type = type) }

    /** Negative: earlier. Positive: later, but never past the current period. */
    fun move(by: Int) = requests.update { it.copy(date = shiftPeriod(it.type, it.date, by, today())) }

    fun goToCurrent() = requests.update { it.copy(date = today()) }

    fun reload() = requests.update { it.copy(attempt = it.attempt + 1) }

    /** After midnight, the period on screen may no longer be the current one. Loads nothing. */
    fun checkToday() = mutableState.update { it.copy(isCurrent = isCurrentPeriod(it.type, it.date, today())) }

    private suspend fun load(selection: Selection?, request: Request) {
        val (type, date) = request
        val before = mutableState.value
        val samePeriod = selection == shownSelection && type == before.type && date == before.date
        shownSelection = selection
        val loading = HistoryState(
            type,
            date,
            isCurrentPeriod(type, date, today()),
            loading = selection != null,
            needsInverter = selection == null,
            data = before.data.takeIf { samePeriod },
        )
        mutableState.value = loading
        if (selection == null) return
        // Stepping quickly through periods must not use up the SolaX request limit.
        delay(SETTLE_MILLIS)
        val result: ApiResult<List<Any>> = when (type) {
            PeriodType.Day -> history.day(date)
            PeriodType.Month -> history.month(YearMonth.from(date))
            PeriodType.Year -> history.year(date.year)
        }
        mutableState.value = when (result) {
            is ApiResult.Failure -> loading.copy(loading = false, error = result.error)
            is ApiResult.Success -> loading.copy(loading = false, data = historyData(type, date, result.value))
        }
    }

    private fun historyData(type: PeriodType, date: LocalDate, values: List<Any>): HistoryData =
        if (type == PeriodType.Day) {
            HistoryData.Power(values.filterIsInstance<PowerPoint>())
        } else {
            HistoryData.Energy(startedBars(values.filterIsInstance<EnergyBar>(), type, date, today()))
        }

    private fun today(): LocalDate = LocalDate.now(clock.withZone(ZoneId.systemDefault()))

    private companion object {
        const val SETTLE_MILLIS = 300L
    }
}
