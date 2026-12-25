package com.solaxmonitor.app.ui.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.solaxmonitor.app.R
import com.solaxmonitor.app.data.ChargeSource
import com.solaxmonitor.app.data.DisplaySettingsStore
import com.solaxmonitor.app.data.Priority
import com.solaxmonitor.app.data.live.WorkMode
import com.solaxmonitor.app.ui.LoadingScreen
import com.solaxmonitor.app.ui.ScreenHeader
import com.solaxmonitor.app.ui.label

private val WORK_MODES = listOf(WorkMode.SelfUse, WorkMode.BackUp, WorkMode.ForceTimeUse, WorkMode.FeedInPriority)
private val BACK_TO_GRID = listOf(10, 15, 20, 25, 30, 40, 50)

@Composable
fun FlowSettingsScreen(onBack: () -> Unit, viewModel: FlowSettingsViewModel = hiltViewModel()) {
    val state by viewModel.settings.collectAsStateWithLifecycle()
    val settings = state ?: return LoadingScreen()
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ScreenHeader(R.string.flow_settings_title, onBack)
        if (viewModel.failed) Text(stringResource(R.string.picker_save_failed), color = MaterialTheme.colorScheme.error)
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .toggleable(settings.liveFlow, role = Role.Switch) { on -> viewModel.update { it.copy(liveFlow = on) } },
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.flow_live), style = MaterialTheme.typography.titleMedium)
                Explanation(R.string.flow_live_text)
            }
            Switch(settings.liveFlow, onCheckedChange = null)
        }
        Choice(
            R.string.flow_check, DisplaySettingsStore.CHECK_SECONDS, settings.checkSeconds, enabled = settings.liveFlow,
            name = { stringResource(R.string.flow_check_seconds, it) },
        ) { chosen -> if (chosen != null) viewModel.update { it.copy(checkSeconds = chosen) } }
        Explanation(R.string.flow_check_text)
        HorizontalDivider()
        Text(
            stringResource(R.string.own_title),
            Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleLarge,
        )
        Explanation(R.string.own_text)
        Choice(R.string.work_mode, WORK_MODES, settings.workMode, unset = true, name = { stringResource(it.label) }) { chosen ->
            viewModel.update { it.copy(workMode = chosen) }
        }
        Choice(
            R.string.own_priority, Priority.entries, settings.priority, unset = true, name = { stringResource(it.label) },
        ) { chosen -> viewModel.update { it.copy(priority = chosen) } }
        Choice(
            R.string.own_charge_source, ChargeSource.entries, settings.chargeSource, unset = true,
            name = { stringResource(it.label) },
        ) { chosen -> viewModel.update { it.copy(chargeSource = chosen) } }
        Choice(
            R.string.own_back_to_grid, BACK_TO_GRID, settings.backToGridPercent, unset = true,
            name = { stringResource(R.string.value_percent, it.toString()) },
        ) { chosen -> viewModel.update { it.copy(backToGridPercent = chosen) } }
    }
}

@Composable
private fun Explanation(@StringRes text: Int) {
    Text(stringResource(text), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** With [unset], the owner can also go back to having made no choice, which is null. */
@Composable
private fun <T : Any> Choice(
    @StringRes title: Int,
    options: List<T>,
    selected: T?,
    enabled: Boolean = true,
    unset: Boolean = false,
    name: @Composable (T) -> String,
    onSelect: (T?) -> Unit,
) {
    Column {
        Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
        FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (unset) {
                FilterChip(selected == null, { onSelect(null) }, { Text(stringResource(R.string.own_unset)) }, enabled = enabled)
            }
            options.forEach { option ->
                FilterChip(selected == option, { onSelect(option) }, { Text(name(option)) }, enabled = enabled)
            }
        }
    }
}
