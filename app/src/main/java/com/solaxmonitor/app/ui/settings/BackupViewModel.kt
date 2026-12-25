package com.solaxmonitor.app.ui.settings

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.solaxmonitor.app.data.SolaxRepository
import com.solaxmonitor.app.data.api.ApiResult
import com.solaxmonitor.app.data.audit.AuditEvent
import com.solaxmonitor.app.data.audit.AuditLog
import com.solaxmonitor.app.data.audit.AuditResult
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@HiltViewModel
class BackupViewModel @Inject constructor(
    private val repository: SolaxRepository,
    private val audit: AuditLog,
    @param:ApplicationContext private val context: Context,
) : ViewModel() {
    /** Null when there is no result to show. */
    var succeeded by mutableStateOf<Boolean?>(null)
        private set

    /** In memory only, while the owner picks a location. */
    private var password: String? = null

    fun start(password: String) {
        succeeded = null
        this.password = password
    }

    /** [uri] is null if the owner cancelled the file picker. */
    fun save(uri: Uri?) {
        val chosen = password
        password = null
        if (uri == null) return
        if (chosen == null) {
            // Android ended the app while the file picker was open, so the password is gone and the file is empty.
            succeeded = false
            return
        }
        viewModelScope.launch {
            val backup = repository.credentialBackup(chosen.toCharArray())
            val saved = backup is ApiResult.Success && withContext(Dispatchers.IO) { write(uri, backup.value) }
            audit.record(AuditEvent.CredentialsBackedUp, if (saved) AuditResult.Success else AuditResult.Unexpected)
            succeeded = saved
        }
    }

    private fun write(uri: Uri, bytes: ByteArray): Boolean = try {
        context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes) } != null
    } catch (_: IOException) {
        false
    } catch (_: SecurityException) {
        false
    }
}
