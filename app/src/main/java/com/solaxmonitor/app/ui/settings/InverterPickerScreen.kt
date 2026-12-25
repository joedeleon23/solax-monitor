package com.solaxmonitor.app.ui.settings

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.solaxmonitor.app.R
import com.solaxmonitor.app.data.api.ApiResult
import com.solaxmonitor.app.ui.ScreenHeader
import com.solaxmonitor.app.ui.inverterLabel
import com.solaxmonitor.app.ui.message

@Composable
fun InverterPickerScreen(onBack: () -> Unit, viewModel: InverterPickerViewModel = hiltViewModel()) {
    val plant = viewModel.chosenPlant
    val saveState = viewModel.saveState
    val saving = saveState == SaveState.Saving
    // From the inverters, Back first returns to the plants.
    val backToPlants = plant != null && !saving

    LaunchedEffect(saveState) { if (saveState == SaveState.Saved) onBack() }
    BackHandler(enabled = backToPlants, onBack = viewModel::backToPlants)

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ScreenHeader(R.string.picker_title, if (backToPlants) viewModel::backToPlants else onBack)
        if (plant == null) {
            Options(
                title = R.string.picker_plants,
                result = viewModel.plants,
                empty = R.string.picker_plants_empty,
                enabled = true,
                onRetry = viewModel::loadPlants,
                name = { it.plantName ?: stringResource(R.string.plant_unnamed) },
                onChoose = viewModel::choosePlant,
            )
        } else {
            Options(
                title = R.string.picker_inverters,
                result = viewModel.inverters,
                empty = R.string.picker_inverters_empty,
                enabled = !saving,
                onRetry = { viewModel.choosePlant(plant) },
                name = { inverterLabel(it.deviceModelName, it.deviceSn) },
                onChoose = { viewModel.chooseInverter(plant, it) },
            )
        }
        Box(Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
            when (saveState) {
                SaveState.Saving -> Progress(R.string.reading_first)
                SaveState.Failed ->
                    Text(stringResource(R.string.picker_save_failed), color = MaterialTheme.colorScheme.error)
                SaveState.Idle, SaveState.Saved -> Unit
            }
        }
    }
}

/** A null [result] means loading. */
@Composable
private fun <T> Options(
    @StringRes title: Int,
    result: ApiResult<List<T>>?,
    @StringRes empty: Int,
    enabled: Boolean,
    onRetry: () -> Unit,
    name: @Composable (T) -> String,
    onChoose: (T) -> Unit,
) {
    val options = (result as? ApiResult.Success)?.value.orEmpty()
    Text(
        stringResource(title),
        Modifier.semantics { heading() },
        style = MaterialTheme.typography.titleMedium,
    )
    Box(Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
        when (result) {
            null -> Progress(R.string.loading)
            is ApiResult.Failure ->
                Text(stringResource(result.error.message), color = MaterialTheme.colorScheme.error)
            is ApiResult.Success -> if (options.isEmpty()) Text(stringResource(empty))
        }
    }
    if (result != null && options.isEmpty()) {
        OutlinedButton(onRetry, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.retry)) }
    }
    options.forEach { option ->
        Column {
            Box(
                Modifier
                    .fillMaxWidth()
                    .clickable(enabled = enabled, role = Role.Button) { onChoose(option) }
                    .heightIn(min = 48.dp)
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.CenterStart,
            ) { Text(name(option), style = MaterialTheme.typography.bodyLarge) }
            HorizontalDivider()
        }
    }
}

@Composable
private fun Progress(@StringRes text: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(24.dp))
        Text(stringResource(text))
    }
}
