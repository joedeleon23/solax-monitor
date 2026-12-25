package com.solaxmonitor.app.ui.audit

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.solaxmonitor.app.R
import com.solaxmonitor.app.data.audit.AuditEntry
import com.solaxmonitor.app.data.audit.AuditEvent
import com.solaxmonitor.app.ui.ConfirmDialog
import com.solaxmonitor.app.ui.LoadingScreen
import com.solaxmonitor.app.ui.ScreenHeader
import com.solaxmonitor.app.ui.label
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
fun AuditLogScreen(onBack: () -> Unit, viewModel: AuditLogViewModel = hiltViewModel()) {
    val entries by viewModel.entries.collectAsStateWithLifecycle()
    var filter by rememberSaveable { mutableStateOf<AuditEvent?>(null) }
    var confirmClear by rememberSaveable { mutableStateOf(false) }
    val shown = remember(entries, filter) { entries?.filter { filter == null || it.event == filter } }
    val timeFormat = remember {
        DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM).withZone(ZoneId.systemDefault())
    }
    val fileName = stringResource(R.string.audit_export_file)
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) viewModel.export(uri)
    }

    if (shown == null) {
        LoadingScreen()
        return
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ScreenHeader(R.string.audit_title, onBack)
                val buttonModifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                OutlinedButton({ exportLauncher.launch(fileName) }, buttonModifier) {
                    Text(stringResource(R.string.audit_export))
                }
                Text(
                    stringResource(R.string.audit_export_help),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ExportResult(viewModel.exportSucceeded)
                OutlinedButton({ confirmClear = true }, buttonModifier) {
                    Text(stringResource(R.string.audit_clear))
                }
                EventFilter(filter, onSelect = { filter = it })
            }
        }
        if (shown.isEmpty()) {
            item {
                Text(
                    stringResource(if (filter == null) R.string.audit_empty else R.string.audit_no_match),
                    Modifier.padding(vertical = 24.dp),
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
        }
        items(shown, key = { it.id }) { EntryRow(it, timeFormat) }
    }

    if (confirmClear) {
        ConfirmDialog(
            title = R.string.audit_clear_title,
            text = R.string.audit_clear_text,
            confirm = R.string.audit_clear_confirm,
            onConfirm = {
                filter = null
                viewModel.clear()
            },
            onDismiss = { confirmClear = false },
        )
    }
}

@Composable
private fun ExportResult(succeeded: Boolean?) {
    Box(Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
        when (succeeded) {
            null -> Unit
            true -> Text(stringResource(R.string.audit_exported))
            false -> Text(stringResource(R.string.audit_export_failed), color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun EventFilter(selected: AuditEvent?, onSelect: (AuditEvent?) -> Unit) {
    Row(
        Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        EventChip(R.string.audit_filter_all, selected == null) { onSelect(null) }
        AuditEvent.entries.forEach { event -> EventChip(event.label, selected == event) { onSelect(event) } }
    }
}

@Composable
private fun EventChip(@StringRes label: Int, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(stringResource(label)) },
        // The tick shows the selection without relying on colour. TalkBack reads the chip's own selected state.
        leadingIcon = if (selected) {
            { Icon(painterResource(R.drawable.ic_check), contentDescription = null, Modifier.size(18.dp)) }
        } else {
            null
        },
    )
}

@Composable
private fun EntryRow(entry: AuditEntry, timeFormat: DateTimeFormatter) {
    Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
        Column(Modifier.padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(entry.event.label), style = MaterialTheme.typography.titleSmall)
            Text(stringResource(entry.result.label), style = MaterialTheme.typography.bodyMedium)
            Text(
                timeFormat.format(Instant.ofEpochMilli(entry.timestampMillis)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        HorizontalDivider()
    }
}
