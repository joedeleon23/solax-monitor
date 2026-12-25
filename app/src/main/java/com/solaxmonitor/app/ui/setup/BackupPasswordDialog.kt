package com.solaxmonitor.app.ui.setup

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.solaxmonitor.app.R
import com.solaxmonitor.app.data.credentials.CredentialBackup

/** Asks for the backup password: twice with a minimum length for a new backup, once to open one. */
@Composable
fun BackupPasswordDialog(isNew: Boolean, onDone: (String) -> Unit, onDismiss: () -> Unit) {
    // In memory only, so never rememberSaveable.
    var password by remember { mutableStateOf("") }
    var repeated by remember { mutableStateOf("") }
    val valid = if (isNew) {
        password.length >= CredentialBackup.MIN_PASSWORD_LENGTH && password == repeated
    } else {
        password.isNotEmpty()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        title = { Text(stringResource(if (isNew) R.string.backup_title else R.string.restore_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(if (isNew) R.string.backup_text else R.string.restore_text))
                PasswordField(password, R.string.backup_password) { password = it }
                if (isNew) {
                    PasswordField(
                        repeated,
                        R.string.backup_password_repeat,
                        error = R.string.backup_password_mismatch.takeIf { repeated.isNotEmpty() && repeated != password },
                    ) { repeated = it }
                }
            }
        },
        confirmButton = {
            TextButton({ onDone(password) }, enabled = valid) {
                Text(stringResource(if (isNew) R.string.backup_choose_location else R.string.restore_confirm))
            }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun PasswordField(
    value: String,
    @StringRes label: Int,
    @StringRes error: Int? = null,
    onValueChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(stringResource(label)) },
        supportingText = error?.let { { Text(stringResource(it)) } },
        isError = error != null,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password),
        singleLine = true,
    )
}
