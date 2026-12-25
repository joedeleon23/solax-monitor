package com.solaxmonitor.app.data.history

import com.solaxmonitor.app.data.SolaxRepository
import com.solaxmonitor.app.data.api.ApiResult
import com.solaxmonitor.app.data.api.BatteryLiveDto
import com.solaxmonitor.app.data.api.EnergyRowDto
import com.solaxmonitor.app.data.api.InverterLiveDto
import com.solaxmonitor.app.data.live.LiveRepository
import com.solaxmonitor.app.data.live.Selection
import com.solaxmonitor.app.data.live.liveSnapshot
import java.time.Clock
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeParseException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Power in W at one moment of a day. Signs and nulls as in LiveSnapshot. */
data class PowerPoint(
    val minuteOfDay: Int,
    val pvWatts: Double?,
    val loadWatts: Double?,
    val gridWatts: Double?,
    val batteryWatts: Double?,
    val batteryPercent: Double?,
)

/** Energy in kWh. [period] is the day of the month, or the month of the year. */
data class EnergyBar(
    val period: Int,
    val pvKwh: Double?,
    /** SolaX does not count off-grid use here, so this can be too low, or 0. */
    val loadKwh: Double?,
    val importKwh: Double?,
    val exportKwh: Double?,
    val chargedKwh: Double?,
    val dischargedKwh: Double?,
)

/** Without a selected inverter every list is empty. */
@Singleton
class HistoryRepository @Inject constructor(
    private val solax: SolaxRepository,
    private val live: LiveRepository,
    private val clock: Clock,
) {
    private class Cached(val value: List<Any>, val atMillis: Long, val complete: Boolean)

    /** In memory only. Finished periods do not change, and the current one is asked for at most every five minutes. */
    private val cache = object : LinkedHashMap<Any, Cached>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<Any, Cached>) = size > MAX_CACHED
    }

    suspend fun day(date: LocalDate): ApiResult<List<PowerPoint>> = cached(date, date.plusDays(1)) { loadDay(it, date) }

    private class HomeEnergy(
        val selection: Selection,
        val day: LocalDate,
        val kwh: Double?,
        val atMillis: Long,
        val validMillis: Long,
    )

    private val homeLock = Mutex()
    private val home = MutableStateFlow<HomeEnergy?>(null)

    /** Calculated from today's history. Null until [updateHomeToday] has read it for the chosen inverter. */
    val homeKwhToday: Flow<Double?> = combine(home, live.selection) { home, selection ->
        home?.takeIf { it.selection == selection && it.day == today() }?.kwh
    }

    /** Up to four requests, so at most every 15 minutes, or 5 after a failure, however often screens ask. */
    suspend fun updateHomeToday(): Unit = homeLock.withLock {
        val selection = live.selection.first() ?: return
        val day = today()
        val now = clock.millis()
        val last = home.value?.takeIf { it.selection == selection && it.day == day }
        if (last != null && now - last.atMillis in 0 until last.validMillis) return
        val points = day(day)
        if (live.selection.first() != selection) return
        home.value = when (points) {
            is ApiResult.Success -> HomeEnergy(selection, day, loadKwh(points.value), now, HOME_VALID_MILLIS)
            is ApiResult.Failure -> HomeEnergy(selection, day, last?.kwh, now, CURRENT_VALID_MILLIS)
        }
    }

    private fun today(): LocalDate = clock.instant().atZone(ZoneId.systemDefault()).toLocalDate()

    suspend fun month(month: YearMonth): ApiResult<List<EnergyBar>> =
        cached(month, month.plusMonths(1).atDay(1)) { bars(it, dateType = 2, month.toString(), ::dayOfMonth) }

    suspend fun year(year: Int): ApiResult<List<EnergyBar>> =
        cached(year, LocalDate.of(year + 1, 1, 1)) { bars(it, dateType = 1, year.toString(), ::monthOfYear) }

    private suspend fun loadDay(selection: Selection, date: LocalDate): ApiResult<List<PowerPoint>> {
        // shortcut: uses the phone's time zone, read plantLocalTime's offset if the phone is ever used far from the plant.
        val start = startMillis(date)
        val end = minOf(startMillis(date.plusDays(1)), clock.millis())
        val inverter = mutableListOf<InverterLiveDto>()
        val battery = mutableListOf<BatteryLiveDto>()
        for (from in start until end step MAX_WINDOW_MILLIS) {
            val times = from..minOf(from + MAX_WINDOW_MILLIS, end) - 1
            when (val part = solax.inverterHistory(selection.inverterSn, times, INTERVAL_MINUTES)) {
                is ApiResult.Failure -> return part
                is ApiResult.Success -> inverter += part.value
            }
            when (val part = solax.batteryHistory(selection.inverterSn, times, INTERVAL_MINUTES)) {
                is ApiResult.Failure -> return part
                is ApiResult.Success -> battery += part.value
            }
        }
        return ApiResult.Success(powerPoints(date, inverter, battery))
    }

    private suspend fun bars(
        selection: Selection,
        dateType: Int,
        date: String,
        period: (String) -> Int?,
    ): ApiResult<List<EnergyBar>> =
        when (val rows = solax.energyStats(selection.plantId, dateType, date)) {
            is ApiResult.Failure -> rows
            is ApiResult.Success -> ApiResult.Success(
                rows.value.mapNotNull { row ->
                    row.date?.takeIf { it.startsWith("$date-") }?.let(period)?.let { energyBar(it, row) }
                }.sortedBy { it.period },
            )
        }

    private suspend fun <T : Any> cached(
        period: Any,
        endsOn: LocalDate,
        load: suspend (Selection) -> ApiResult<List<T>>,
    ): ApiResult<List<T>> {
        val selection = live.selection.first() ?: return ApiResult.Success(emptyList())
        val key = selection to period
        val now = clock.millis()
        synchronized(cache) { cache[key] }?.let {
            @Suppress("UNCHECKED_CAST") // The period's type decides the list's type.
            if (it.complete || now - it.atMillis in 0 until CURRENT_VALID_MILLIS) {
                return ApiResult.Success(it.value as List<T>)
            }
        }
        val result = live.limited { load(selection) }
        if (result is ApiResult.Success) {
            // The inverter may report its last values a little late.
            val complete = now > startMillis(endsOn) + LATE_DATA_MILLIS
            synchronized(cache) { cache[key] = Cached(result.value, now, complete) }
        }
        return result
    }

    private fun startMillis(date: LocalDate) = date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private companion object {
        const val MAX_WINDOW_MILLIS = 12 * 60 * 60 * 1_000L
        const val CURRENT_VALID_MILLIS = 5 * 60 * 1_000L
        const val HOME_VALID_MILLIS = 15 * 60 * 1_000L
        const val LATE_DATA_MILLIS = 60 * 60 * 1_000L
        const val MAX_CACHED = 60
    }
}

/** Joins inverter and battery values of the same plant minute, with the same rules as the live dashboard. */
fun powerPoints(date: LocalDate, inverter: List<InverterLiveDto>, battery: List<BatteryLiveDto>): List<PowerPoint> {
    val batteries = battery.groupBy { it.plantLocalTime?.take(MINUTE_LENGTH) }
    return inverter.mapNotNull { row ->
        val time = row.plantLocalTime?.take(MINUTE_LENGTH)?.takeIf { it.startsWith("$date ") } ?: return@mapNotNull null
        val clockTime = parseOrNull { LocalTime.parse(time.substringAfter(' ')) } ?: return@mapNotNull null
        val reading = liveSnapshot(row, batteries[time].orEmpty(), nowMillis = 0)
        PowerPoint(
            clockTime.hour * 60 + clockTime.minute,
            reading.pvWatts, reading.loadWatts, reading.gridWatts, reading.batteryWatts, reading.batteryPercent,
        )
    }.distinctBy { it.minuteOfDay }.sortedBy { it.minuteOfDay }
}

private fun dayOfMonth(date: String): Int? = parseOrNull { LocalDate.parse(date).dayOfMonth }

private fun monthOfYear(date: String): Int? = parseOrNull { YearMonth.parse(date).monthValue }

private inline fun <T> parseOrNull(parse: () -> T): T? = try {
    parse()
} catch (_: DateTimeParseException) {
    null
}

private fun energyBar(period: Int, row: EnergyRowDto) = EnergyBar(
    period, row.pvGeneration, row.loadConsumption, row.importEnergy, row.exportEnergy,
    row.batteryCharged, row.batteryDischarged,
)

/**
 * Energy used at home so far, added up from the load. SolaX has no daily total that counts off-grid use.
 * shortcut: a gap in the history counts as no use, interpolate if gaps ever turn out to be common.
 */
fun loadKwh(points: List<PowerPoint>): Double? =
    points.mapNotNull { it.loadWatts }.takeIf { it.isNotEmpty() }?.let { it.sum() * INTERVAL_MINUTES / 60 / 1_000 }

private const val INTERVAL_MINUTES = 15

/** "2026-12-24 18:35" */
private const val MINUTE_LENGTH = 16
