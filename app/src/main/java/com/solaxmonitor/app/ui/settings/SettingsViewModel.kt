package com.solaxmonitor.app.ui.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.solaxmonitor.app.data.SolaxRepository
import com.solaxmonitor.app.data.api.ApiResult
import com.solaxmonitor.app.data.live.LiveRepository
import com.solaxmonitor.app.data.live.Selection
import com.solaxmonitor.app.ui.ConnectionStatus
import com.solaxmonitor.app.ui.toConnectionStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val repository: SolaxRepository,
    private val live: LiveRepository,
) : ViewModel() {
    val selection: StateFlow<Selection?> =
        live.selection.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    var status by mutableStateOf<ConnectionStatus>(ConnectionStatus.Idle)
        private set

    fun testConnection() {
        if (status == ConnectionStatus.Busy) return
        status = ConnectionStatus.Busy
        viewModelScope.launch { status = live.limited { repository.testConnection() }.toConnectionStatus() }
    }

    /** An old result says nothing about new credentials. */
    fun clearStatus() {
        status = ConnectionStatus.Idle
    }

    fun removeCredentials() {
        viewModelScope.launch {
            val result = repository.removeCredentials()
            if (result is ApiResult.Failure) status = ConnectionStatus.Failed(result.error)
        }
    }
}
