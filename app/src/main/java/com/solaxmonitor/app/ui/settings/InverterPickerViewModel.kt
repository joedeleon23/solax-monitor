package com.solaxmonitor.app.ui.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.solaxmonitor.app.data.api.ApiError
import com.solaxmonitor.app.data.api.ApiResult
import com.solaxmonitor.app.data.api.InverterDto
import com.solaxmonitor.app.data.api.PlantDto
import com.solaxmonitor.app.data.live.LiveRepository
import com.solaxmonitor.app.data.live.Selection
import com.solaxmonitor.app.ui.isPaused
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

enum class SaveState { Idle, Saving, Saved, Failed }

@HiltViewModel
class InverterPickerViewModel @Inject constructor(private val live: LiveRepository) : ViewModel() {
    /** Null while loading. */
    var plants by mutableStateOf<ApiResult<List<PlantDto>>?>(null)
        private set

    /** Null while loading. Belongs to [chosenPlant]. */
    var inverters by mutableStateOf<ApiResult<List<InverterDto>>?>(null)
        private set
    var chosenPlant by mutableStateOf<PlantDto?>(null)
        private set
    var saveState by mutableStateOf(SaveState.Idle)
        private set

    private var invertersJob: Job? = null

    init {
        loadPlants()
    }

    fun loadPlants() {
        plants = null
        viewModelScope.launch { plants = unlessPaused { live.plants() } }
    }

    fun choosePlant(plant: PlantDto) {
        chosenPlant = plant
        inverters = null
        saveState = SaveState.Idle
        invertersJob?.cancel()
        invertersJob = viewModelScope.launch { inverters = unlessPaused { live.inverters(plant.plantId) } }
    }

    fun backToPlants() {
        invertersJob?.cancel()
        chosenPlant = null
    }

    /** Also waits for the first reading, because leaving this screen would cancel it. */
    fun chooseInverter(plant: PlantDto, inverter: InverterDto) {
        if (saveState == SaveState.Saving) return
        saveState = SaveState.Saving
        viewModelScope.launch {
            saveState = try {
                live.select(Selection(plant.plantId, plant.plantName, inverter.deviceSn, inverter.deviceModelName))
                SaveState.Saved
            } catch (_: IOException) {
                SaveState.Failed
            }
        }
    }

    /** These lists are not covered by the repository's own pause after a rate-limit reply. */
    private suspend fun <T> unlessPaused(request: suspend () -> ApiResult<T>): ApiResult<T> =
        if (isPaused(live.status.value.pausedUntilMillis, System.currentTimeMillis())) {
            ApiResult.Failure(ApiError.RateLimited)
        } else {
            request()
        }
}
