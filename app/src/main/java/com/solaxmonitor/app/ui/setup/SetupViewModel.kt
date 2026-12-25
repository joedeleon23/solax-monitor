package com.solaxmonitor.app.ui.setup

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.solaxmonitor.app.data.SolaxRepository
import com.solaxmonitor.app.data.credentials.CredentialBackup
import com.solaxmonitor.app.data.credentials.Credentials
import com.solaxmonitor.app.data.credentials.normalizeBaseUrl
import com.solaxmonitor.app.ui.ConnectionStatus
import com.solaxmonitor.app.ui.toConnectionStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Typed values live in memory only. Never move them to SavedStateHandle, which Android writes to disk. */
@HiltViewModel
class SetupViewModel @Inject constructor(
    private val repository: SolaxRepository,
    @param:ApplicationContext private val context: Context,
) : ViewModel() {
    var restoreFailed by mutableStateOf(false)
        private set

    var baseUrl by mutableStateOf("")
        private set
    var clientId by mutableStateOf("")
    var clientSecret by mutableStateOf("")
    var plantName by mutableStateOf("")
    var urlInvalid by mutableStateOf(false)
        private set
    var status by mutableStateOf<ConnectionStatus>(ConnectionStatus.Idle)
        private set

    val canConnect: Boolean
        get() = status != ConnectionStatus.Busy &&
            baseUrl.isNotBlank() && clientId.isNotBlank() && clientSecret.isNotBlank()

    fun updateBaseUrl(value: String) {
        baseUrl = value
        urlInvalid = false
    }

    /** Opens a backup file and signs in with it. Nothing is saved unless the sign-in works. */
    fun restore(file: Uri, password: String) {
        if (status == ConnectionStatus.Busy) return
        restoreFailed = false
        status = ConnectionStatus.Busy
        viewModelScope.launch {
            val credentials = withContext(Dispatchers.IO) {
                read(file)?.let { CredentialBackup.decrypt(it, password.toCharArray()) }
            }
            if (credentials == null) {
                restoreFailed = true
                status = ConnectionStatus.Idle
            } else {
                status = repository.connect(credentials).toConnectionStatus()
                if (status is ConnectionStatus.Connected) clearFields()
            }
        }
    }

    private fun read(file: Uri): ByteArray? = try {
        context.contentResolver.openInputStream(file)?.use { it.readNBytes(CredentialBackup.MAX_FILE_BYTES + 1) }
    } catch (_: IOException) {
        null
    } catch (_: SecurityException) {
        null
    }

    fun connect() {
        if (!canConnect) return
        restoreFailed = false
        val url = normalizeBaseUrl(baseUrl)
        if (url == null) {
            urlInvalid = true
            status = ConnectionStatus.Idle
            return
        }
        status = ConnectionStatus.Busy
        viewModelScope.launch {
            val credentials = Credentials(url, clientId.trim(), clientSecret.trim(), plantName.trim())
            status = repository.connect(credentials).toConnectionStatus()
            if (status is ConnectionStatus.Connected) clearFields()
        }
    }

    /** Typed secrets must not come back when this form is opened again later. */
    fun clearFields() {
        baseUrl = ""
        clientId = ""
        clientSecret = ""
        plantName = ""
    }
}
