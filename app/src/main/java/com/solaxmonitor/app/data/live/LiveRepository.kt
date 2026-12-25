package com.solaxmonitor.app.data.live

import com.solaxmonitor.app.data.SolaxRepository
import com.solaxmonitor.app.data.api.ApiError
import com.solaxmonitor.app.data.api.ApiResult
import com.solaxmonitor.app.data.api.InverterDto
import com.solaxmonitor.app.data.api.PlantDto
import com.solaxmonitor.app.data.audit.AuditEvent
import com.solaxmonitor.app.data.audit.AuditLog
import java.io.IOException
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class RefreshStatus(
    val refreshing: Boolean = false,
    /** Result of the last attempt. The last good reading stays available next to it. */
    val error: ApiError? = null,
    /** The owner has to choose, because there is not exactly one plant with one inverter. */
    val needsSelection: Boolean = false,
    /** After a rate-limit reply, nothing is sent before this time. */
    val pausedUntilMillis: Long? = null,
)

@Singleton
class LiveRepository @Inject constructor(
    private val solax: SolaxRepository,
    private val store: LiveStore,
    private val audit: AuditLog,
    private val clock: Clock,
) {
    private val mutex = Mutex()
    private val mutableStatus = MutableStateFlow(RefreshStatus())
    private var lastAttemptMillis: Long? = null
    private var pauseMillis = FIRST_PAUSE_MILLIS

    /** True while the running refresh only looks for a new reading, which the screen does not show. */
    @Volatile
    private var quietCheck = false

    /** The account for which the owner has to pick. Looking again every five minutes would not change that. */
    private var choiceNeededFor: Int? = null

    /** Used only inside [load], which never runs twice at the same time. */
    private val capacities = mutableMapOf<String, Double?>()

    val selection: Flow<Selection?> = store.selection
    val snapshot: Flow<LiveSnapshot?> = store.snapshot

    /** True while the app still has to ask whether to use credentials kept from an earlier install. */
    val waitingForOwner: Flow<Boolean> = solax.keptFromEarlierInstall
    val status: StateFlow<RefreshStatus> = mutableStatus.asStateFlow()

    suspend fun plants(): ApiResult<List<PlantDto>> = limited { solax.plants() }

    suspend fun inverters(plantId: String): ApiResult<List<InverterDto>> =
        limited { solax.inverters(plantId) }

    /** For requests outside [refresh]: they keep to the same rate-limit pause, and can start one. */
    suspend fun <T> limited(request: suspend () -> ApiResult<T>): ApiResult<T> {
        if (pauseLeftMillis() > 0) return ApiResult.Failure(ApiError.RateLimited)
        return request().also { if ((it as? ApiResult.Failure)?.error == ApiError.RateLimited) pause() }
    }

    /** Throws IOException if the phone cannot save the choice. The picker shows that. */
    suspend fun select(selection: Selection) {
        mutex.withLock {
            store.select(selection)
            audit.record(AuditEvent.SettingsChanged)
            mutableStatus.update { it.copy(needsSelection = false, error = null) }
        }
        refresh()
    }

    /** Refreshes every five minutes for as long as the caller keeps it running, for example while a screen is visible. */
    suspend fun autoRefresh(): Nothing {
        while (true) {
            val sinceLast = lastAttemptMillis?.let { clock.millis() - it }
            // A negative time means the phone clock was moved back, so the last attempt says nothing.
            if (sinceLast != null && sinceLast in 0 until AUTO_REFRESH_MILLIS) {
                delay(AUTO_REFRESH_MILLIS - sinceLast)
            } else if (!tryRefresh()) {
                delay(BUSY_RETRY_MILLIS)
            }
        }
    }

    /**
     * SolaX gets a reading about every five minutes. Around the time the next one is due, this asks for it every
     * [everyMillis], so the dashboard follows quickly without asking for the same reading all the time.
     * After an error it leaves the next attempt to [autoRefresh], so a refused sign-in is not repeated every few seconds.
     */
    suspend fun watchForNewReading(everyMillis: Long): Nothing {
        while (true) {
            delay(everyMillis)
            if (mutableStatus.value.error != null) continue
            val age = store.snapshot.first()?.measuredAtMillis?.let { clock.millis() - it }
            if (age != null && age in NEXT_READING_FROM_MILLIS..NEXT_READING_UNTIL_MILLIS) tryRefresh(onlyIfNew = true)
        }
    }

    /** Does nothing if a full refresh is already running or SolaX asked the app to slow down. */
    suspend fun refresh() {
        if (tryRefresh() || !quietCheck) return
        // The owner asked for more than the quiet check does, so this waits for it and then refreshes.
        mutableStatus.update { it.copy(refreshing = true) }
        mutex.withLock {}
        tryRefresh()
    }

    /** False if another refresh or a selection change is running. */
    private suspend fun tryRefresh(onlyIfNew: Boolean = false): Boolean {
        if (!mutex.tryLock()) return false
        quietCheck = onlyIfNew
        try {
            val now = clock.millis()
            if (pauseLeftMillis() > 0) {
                if (!onlyIfNew) lastAttemptMillis = now
                return true
            }
            val oldPause = mutableStatus.value.pausedUntilMillis
            // A check that may find nothing new does not show as a refresh.
            if (!onlyIfNew) mutableStatus.update { it.copy(refreshing = true) }
            val error = try {
                load(onlyIfNew)
            } catch (_: IOException) {
                ApiError.Unexpected // Phone storage failed. Network errors never arrive as exceptions here.
            }
            // Set only now, so a refresh cancelled by leaving the screen does not count as an attempt.
            if (!onlyIfNew) lastAttemptMillis = now
            // Another request may have started a new pause in the meantime. That one stays.
            val newPause = mutableStatus.value.pausedUntilMillis.takeIf { it != oldPause }
            mutableStatus.update { it.copy(error = error, pausedUntilMillis = newPause) }
            if (newPause == null) {
                if (error == ApiError.RateLimited) pause() else pauseMillis = FIRST_PAUSE_MILLIS
            }
            return true
        } finally {
            quietCheck = false
            mutableStatus.update { it.copy(refreshing = false) }
            mutex.unlock()
        }
    }

    private fun pauseLeftMillis(): Long {
        val until = mutableStatus.value.pausedUntilMillis ?: return 0
        // More than the longest pause is only possible if the phone clock was moved back.
        return (until - clock.millis()).takeIf { it in 1..MAX_PAUSE_MILLIS } ?: 0
    }

    private fun pause() {
        val until = clock.millis() + pauseMillis
        pauseMillis = (pauseMillis * 2).coerceAtMost(MAX_PAUSE_MILLIS)
        mutableStatus.update { it.copy(pausedUntilMillis = until) }
    }

    private suspend fun load(onlyIfNew: Boolean): ApiError? {
        val account = solax.accountVersion
        val saved = store.selection.first()
        if (saved == null && choiceNeededFor == account) return null
        val selection = saved ?: when (val only = findOnlyInverter()) {
            is ApiResult.Failure -> return only.error
            is ApiResult.Success -> {
                mutableStatus.update { it.copy(needsSelection = only.value == null) }
                choiceNeededFor = account.takeIf { only.value == null }
                val found = only.value ?: return null
                if (!solax.ifSameAccount(account) { store.select(found) }) return null
                found
            }
        }
        val inverter = when (val live = solax.inverterLive(selection.inverterSn)) {
            is ApiResult.Failure -> return live.error
            is ApiResult.Success -> live.value.firstOrNull() ?: return ApiError.Unexpected
        }
        if (onlyIfNew && measuredAtMillis(inverter) == store.snapshot.first()?.measuredAtMillis) return null
        val batteries = when (val live = solax.batteriesLive(selection.inverterSn)) {
            is ApiResult.Failure -> return live.error
            is ApiResult.Success -> live.value
        }
        // The live values are worth showing without these two. Only a request limit has to stop the next refresh.
        val totals = solax.plantTotals(selection.plantId)
        val limited = (totals as? ApiResult.Failure)?.error == ApiError.RateLimited
        val capacity = if (limited) totals else pvCapacity(selection.plantId)
        val reading = liveSnapshot(
            inverter, batteries, clock.millis(),
            (totals as? ApiResult.Success)?.value, (capacity as? ApiResult.Success)?.value as? Double,
        )
        store.saveSnapshot(selection, reading)
        return listOf(totals, capacity).map { (it as? ApiResult.Failure)?.error }.find { it == ApiError.RateLimited }
    }

    /** The size of the PV system does not change, so it is looked up once and then taken from the last reading. */
    private suspend fun pvCapacity(plantId: String): ApiResult<Double?> {
        store.snapshot.first()?.details?.pvCapacityKwp?.let { return ApiResult.Success(it) }
        if (plantId !in capacities) {
            when (val plant = solax.plant(plantId)) {
                is ApiResult.Failure -> return plant
                is ApiResult.Success -> capacities[plantId] = plant.value?.pvCapacity
            }
        }
        return ApiResult.Success(capacities[plantId])
    }

    /** Saves the owner a choice when there is only one, or when they typed the plant name. Success(null) means they have to pick. */
    private suspend fun findOnlyInverter(): ApiResult<Selection?> {
        val plant = when (val found = solax.plantToOpen()) {
            is ApiResult.Failure -> return found
            is ApiResult.Success -> found.value ?: return ApiResult.Success(null)
        }
        capacities[plant.plantId] = plant.pvCapacity
        return when (val inverters = solax.inverters(plant.plantId)) {
            is ApiResult.Failure -> inverters
            is ApiResult.Success -> ApiResult.Success(
                inverters.value.singleOrNull()
                    ?.let { Selection(plant.plantId, plant.plantName, it.deviceSn, it.deviceModelName) },
            )
        }
    }

    companion object {
        const val AUTO_REFRESH_MILLIS = 5 * 60 * 1_000L
        const val NEXT_READING_FROM_MILLIS = 5 * 60 * 1_000L
        const val NEXT_READING_UNTIL_MILLIS = 8 * 60 * 1_000L
        const val BUSY_RETRY_MILLIS = 1_000L
        const val FIRST_PAUSE_MILLIS = 15 * 60 * 1_000L
        const val MAX_PAUSE_MILLIS = 2 * 60 * 60 * 1_000L
    }
}
