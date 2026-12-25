package com.solaxmonitor.app.ui.setup

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.solaxmonitor.app.R
import com.solaxmonitor.app.data.api.ApiError
import com.solaxmonitor.app.ui.ConfirmDialog
import com.solaxmonitor.app.ui.ConnectionStatus
import com.solaxmonitor.app.ui.ConnectionStatusMessage
import com.solaxmonitor.app.ui.ScreenHeader

/** Shown once after a reinstall that kept the app's data. */
@Composable
fun KeptCredentialsScreen(error: ApiError?, onUse: () -> Unit, onDelete: () -> Unit) {
    var enterNew by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    if (enterNew) {
        BackHandler { enterNew = false }
        SetupScreen(onBack = { enterNew = false })
        return
    }
    val button = Modifier.fillMaxWidth().heightIn(min = 48.dp)
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        ScreenHeader(R.string.kept_title)
        Text(stringResource(R.string.kept_text))
        Button(onUse, button) { Text(stringResource(R.string.kept_use)) }
        OutlinedButton({ enterNew = true }, button) { Text(stringResource(R.string.kept_enter_new)) }
        TextButton({ confirmDelete = true }, button) { Text(stringResource(R.string.kept_delete)) }
        ConnectionStatusMessage(if (error == null) ConnectionStatus.Idle else ConnectionStatus.Failed(error))
    }
    if (confirmDelete) {
        ConfirmDialog(
            title = R.string.settings_remove_title,
            text = R.string.settings_remove_text,
            confirm = R.string.settings_remove_confirm,
            onConfirm = onDelete,
            onDismiss = { confirmDelete = false },
        )
    }
}
