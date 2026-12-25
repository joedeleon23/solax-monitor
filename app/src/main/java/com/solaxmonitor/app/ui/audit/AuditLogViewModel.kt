package com.solaxmonitor.app.ui.audit

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.solaxmonitor.app.data.audit.AuditEntry
import com.solaxmonitor.app.data.audit.AuditEvent
import com.solaxmonitor.app.data.audit.AuditLog
import com.solaxmonitor.app.data.audit.AuditResult
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@HiltViewModel
class AuditLogViewModel @Inject constructor(
    private val auditLog: AuditLog,
    @param:ApplicationContext private val context: Context,
) : ViewModel() {
    /** Null until the first read finishes. */
    val entries: StateFlow<List<AuditEntry>?> =
        auditLog.entries.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Null when there is no export result to show. */
    var exportSucceeded by mutableStateOf<Boolean?>(null)
        private set

    fun export(uri: Uri) {
        exportSucceeded = null
        viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) { write(uri) }
            auditLog.record(AuditEvent.DataExport, if (saved) AuditResult.Success else AuditResult.Unexpected)
            exportSucceeded = saved
        }
    }

    fun clear() {
        exportSucceeded = null
        viewModelScope.launch { auditLog.clear() }
    }

    private suspend fun write(uri: Uri): Boolean {
        val csv = auditLog.exportCsv().encodeToByteArray()
        return try {
            // "wt" empties the file first, in case the owner chose to overwrite a longer one.
            context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(csv) } != null
        } catch (_: IOException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }
}
