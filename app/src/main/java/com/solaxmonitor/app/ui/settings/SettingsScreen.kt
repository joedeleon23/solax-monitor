package com.solaxmonitor.app.ui.settings

import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.solaxmonitor.app.R
import com.solaxmonitor.app.ui.ConfirmDialog
import com.solaxmonitor.app.ui.ConnectionStatus
import com.solaxmonitor.app.ui.ConnectionStatusMessage
import com.solaxmonitor.app.ui.ScreenHeader
import com.solaxmonitor.app.ui.inverterLabel
import com.solaxmonitor.app.ui.setup.BackupPasswordDialog
import com.solaxmonitor.app.ui.setup.confirmOwner

@Composable
fun SettingsScreen(
    onReplaceCredentials: () -> Unit,
    onChooseInverter: () -> Unit,
    onOpenAuditLog: () -> Unit,
    onOpenFlowSettings: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
    backup: BackupViewModel = hiltViewModel(),
) {
    var confirmRemove by rememberSaveable { mutableStateOf(false) }
    val activity = LocalActivity.current
    var noScreenLock by rememberSaveable { mutableStateOf(false) }
    var askPassword by rememberSaveable { mutableStateOf(false) }
    val backupFile = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream"),
        backup::save,
    )
    val backupName = stringResource(R.string.backup_file)
    val busy = viewModel.status == ConnectionStatus.Busy
    val buttonModifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ScreenHeader(R.string.nav_settings)
        Text(
            stringResource(R.string.settings_connection),
            Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleMedium,
        )
        Button(viewModel::testConnection, buttonModifier, enabled = !busy) {
            Text(stringResource(R.string.settings_test))
        }
        ConnectionStatusMessage(viewModel.status)
        OutlinedButton(
            onClick = {
                viewModel.clearStatus()
                onReplaceCredentials()
            },
            modifier = buttonModifier,
            enabled = !busy,
        ) { Text(stringResource(R.string.settings_replace)) }
        OutlinedButton(
            { if (activity != null) noScreenLock = !confirmOwner(activity) { askPassword = true } },
            buttonModifier,
            enabled = !busy,
        ) {
            Text(stringResource(R.string.backup_title))
        }
        Box(Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
            if (noScreenLock) {
                Text(stringResource(R.string.owner_check_no_lock), color = MaterialTheme.colorScheme.error)
            } else when (backup.succeeded) {
                null -> Unit
                true -> Text(stringResource(R.string.backup_saved))
                false -> Text(stringResource(R.string.backup_failed), color = MaterialTheme.colorScheme.error)
            }
        }
        OutlinedButton({ confirmRemove = true }, buttonModifier, enabled = !busy) {
            Text(stringResource(R.string.settings_remove))
        }
        HorizontalDivider()
        val selection by viewModel.selection.collectAsStateWithLifecycle()
        SettingsRow(
            R.string.picker_title,
            selection?.let {
                val plant = it.plantName ?: stringResource(R.string.plant_unnamed)
                "$plant\n${inverterLabel(it.inverterName, it.inverterSn)}"
            } ?: stringResource(R.string.settings_no_inverter),
            onChooseInverter,
        )
        HorizontalDivider()
        SettingsRow(R.string.flow_settings_title, stringResource(R.string.flow_settings_summary), onOpenFlowSettings)
        HorizontalDivider()
        SettingsRow(R.string.audit_title, stringResource(R.string.settings_audit_summary), onOpenAuditLog)
    }

    if (askPassword) {
        BackupPasswordDialog(
            isNew = true,
            onDone = {
                askPassword = false
                backup.start(it)
                backupFile.launch(backupName)
            },
            onDismiss = { askPassword = false },
        )
    }
    if (confirmRemove) {
        ConfirmDialog(
            title = R.string.settings_remove_title,
            text = R.string.settings_remove_text,
            confirm = R.string.settings_remove_confirm,
            onConfirm = viewModel::removeCredentials,
            onDismiss = { confirmRemove = false },
        )
    }
}

@Composable
private fun SettingsRow(@StringRes title: Int, summary: String, onClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(vertical = 8.dp),
    ) {
        Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
        Text(
            summary,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
