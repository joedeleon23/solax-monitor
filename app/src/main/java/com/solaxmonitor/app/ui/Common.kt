package com.solaxmonitor.app.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.solaxmonitor.app.R
import com.solaxmonitor.app.data.api.ApiError
import com.solaxmonitor.app.data.api.ApiResult

sealed interface ConnectionStatus {
    data object Idle : ConnectionStatus
    data object Busy : ConnectionStatus
    data class Failed(val error: ApiError) : ConnectionStatus
    data class Connected(val plants: Int) : ConnectionStatus
}

fun ApiResult<Int>.toConnectionStatus(): ConnectionStatus = when (this) {
    is ApiResult.Failure -> ConnectionStatus.Failed(error)
    is ApiResult.Success -> ConnectionStatus.Connected(value)
}

/** Stays in the layout even when idle, so TalkBack announces every change of its text. */
@Composable
fun ConnectionStatusMessage(status: ConnectionStatus) {
    Box(Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
        when (status) {
            ConnectionStatus.Idle -> Unit
            ConnectionStatus.Busy -> Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(Modifier.size(24.dp))
                Text(stringResource(R.string.status_connecting))
            }
            is ConnectionStatus.Failed ->
                Text(stringResource(status.error.message), color = MaterialTheme.colorScheme.error)
            is ConnectionStatus.Connected ->
                Text(pluralStringResource(R.plurals.status_connected, status.plants, status.plants))
        }
    }
}

@Composable
fun LoadingScreen() {
    val description = stringResource(R.string.loading)
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(Modifier.semantics { contentDescription = description })
    }
}

@Composable
fun FormattedValue?.shownText(): String =
    if (this == null) stringResource(R.string.value_none) else stringResource(unit.shown, number)

/** The same for TalkBack. */
@Composable
fun FormattedValue?.spokenText(): String =
    if (this == null) stringResource(R.string.value_none_description) else stringResource(unit.spoken, number)

/** Never shows the full serial number. */
@Composable
fun inverterLabel(modelName: String?, serialNumber: String): String = stringResource(
    R.string.inverter_label,
    modelName ?: stringResource(R.string.inverter_unnamed),
    serialNumber.takeLast(4),
)

/** Unlike TopAppBar, this wraps the title instead of cutting it off at large font sizes. */
@Composable
fun ScreenHeader(@StringRes title: Int, onBack: (() -> Unit)? = null) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) {
            IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                Icon(painterResource(R.drawable.ic_back), contentDescription = stringResource(R.string.back))
            }
        }
        Text(
            stringResource(title),
            Modifier.weight(1f).semantics { heading() },
            style = MaterialTheme.typography.headlineSmall,
        )
    }
}

@Composable
fun ConfirmDialog(
    @StringRes title: Int,
    @StringRes text: Int,
    @StringRes confirm: Int,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(title)) },
        text = { Text(stringResource(text)) },
        confirmButton = {
            TextButton(onClick = { onDismiss(); onConfirm() }) { Text(stringResource(confirm)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
