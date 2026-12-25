package com.solaxmonitor.app.ui.setup

import android.net.Uri
import android.view.View
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.solaxmonitor.app.R
import com.solaxmonitor.app.ui.ConnectionStatus
import com.solaxmonitor.app.ui.ConnectionStatusMessage
import com.solaxmonitor.app.ui.ScreenHeader

/** [onBack] is null on first launch, where the start screen replaces this one as soon as credentials exist. */
@Composable
fun SetupScreen(onBack: (() -> Unit)?, viewModel: SetupViewModel = hiltViewModel()) {
    ProtectScreen()
    Column(
        Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        ScreenHeader(
            if (onBack == null) R.string.setup_title else R.string.setup_replace_title,
            onBack?.let { back -> { viewModel.clearFields(); back() } },
        )
        // On first launch an old success may still be here after the credentials were removed, so it is not shown.
        val status = viewModel.status.takeUnless { onBack == null && it is ConnectionStatus.Connected }
            ?: ConnectionStatus.Idle
        if (onBack == null || status !is ConnectionStatus.Connected) CredentialForm(viewModel, replacing = onBack != null)
        ConnectionStatusMessage(status)
        if (onBack == null || status !is ConnectionStatus.Connected) {
            RestoreBackup(viewModel, enabled = status != ConnectionStatus.Busy)
        }
        if (onBack != null && status is ConnectionStatus.Connected) {
            Button(onBack, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.done)) }
        }
    }
}

@Composable
private fun RestoreBackup(viewModel: SetupViewModel, enabled: Boolean) {
    var file by rememberSaveable { mutableStateOf<Uri?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { file = it }
    OutlinedButton(
        { picker.launch(arrayOf("*/*")) },
        Modifier.fillMaxWidth().heightIn(min = 48.dp),
        enabled = enabled,
    ) { Text(stringResource(R.string.restore_title)) }
    Box(Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
        if (viewModel.restoreFailed) {
            Text(stringResource(R.string.restore_failed), color = MaterialTheme.colorScheme.error)
        }
    }
    file?.let { chosen ->
        BackupPasswordDialog(
            isNew = false,
            onDone = {
                file = null
                viewModel.restore(chosen, it)
            },
            onDismiss = { file = null },
        )
    }
}

@Composable
private fun CredentialForm(viewModel: SetupViewModel, replacing: Boolean) {
    var secretVisible by remember { mutableStateOf(false) }
    val urlFocus = remember { FocusRequester() }
    val busy = viewModel.status == ConnectionStatus.Busy

    // Brings the field and its error into view, and TalkBack to it.
    LaunchedEffect(viewModel.urlInvalid) { if (viewModel.urlInvalid) urlFocus.requestFocus() }

    Text(stringResource(R.string.setup_intro))
    if (replacing) Text(stringResource(R.string.setup_replace_intro))

    CredentialField(
        value = viewModel.baseUrl,
        onValueChange = viewModel::updateBaseUrl,
        label = R.string.field_base_url,
        help = if (viewModel.urlInvalid) R.string.field_base_url_error else R.string.field_base_url_help,
        keyboardType = KeyboardType.Uri,
        readOnly = busy,
        isError = viewModel.urlInvalid,
        modifier = Modifier.focusRequester(urlFocus),
    )
    CredentialField(
        value = viewModel.clientId,
        onValueChange = { viewModel.clientId = it },
        label = R.string.field_client_id,
        help = R.string.field_client_id_help,
        keyboardType = KeyboardType.Ascii,
        readOnly = busy,
    )
    Column {
        CredentialField(
            value = viewModel.clientSecret,
            onValueChange = { viewModel.clientSecret = it },
            label = R.string.field_client_secret,
            help = R.string.field_client_secret_help,
            keyboardType = KeyboardType.Password,
            readOnly = busy,
            visualTransformation = if (secretVisible) VisualTransformation.None else PasswordVisualTransformation(),
        )
        TextButton({ secretVisible = !secretVisible }, Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(if (secretVisible) R.string.hide_client_secret else R.string.show_client_secret))
        }
    }
    CredentialField(
        value = viewModel.plantName,
        onValueChange = { viewModel.plantName = it },
        label = R.string.field_plant_name,
        help = R.string.field_plant_name_help,
        keyboardType = KeyboardType.Text,
        readOnly = busy,
        onDone = viewModel::connect,
    )

    Text(
        stringResource(R.string.setup_storage),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Button(viewModel::connect, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = viewModel.canConnect) {
        Text(stringResource(R.string.connect))
    }
}

@Composable
private fun CredentialField(
    value: String,
    onValueChange: (String) -> Unit,
    @StringRes label: Int,
    @StringRes help: Int,
    keyboardType: KeyboardType,
    readOnly: Boolean,
    modifier: Modifier = Modifier,
    isError: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    onDone: (() -> Unit)? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        readOnly = readOnly,
        label = { Text(stringResource(label)) },
        supportingText = { Text(stringResource(help)) },
        isError = isError,
        visualTransformation = visualTransformation,
        keyboardOptions = KeyboardOptions(
            autoCorrectEnabled = false,
            keyboardType = keyboardType,
            imeAction = if (onDone == null) ImeAction.Next else ImeAction.Done,
        ),
        keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
        singleLine = true,
    )
}

/**
 * Blocks screenshots, screen recording and the recent-apps preview, and keeps autofill services away.
 * Android also turns content capture off for windows with FLAG_SECURE.
 */
@Composable
private fun ProtectScreen() {
    val window = LocalActivity.current?.window
    val view = LocalView.current
    DisposableEffect(window, view) {
        val autofill = view.importantForAutofill
        window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        view.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            view.importantForAutofill = autofill
        }
    }
}
