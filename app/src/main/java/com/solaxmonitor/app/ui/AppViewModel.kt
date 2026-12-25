package com.solaxmonitor.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.solaxmonitor.app.data.SolaxRepository
import com.solaxmonitor.app.data.api.ApiError
import com.solaxmonitor.app.data.api.ApiResult
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class StartState { Loading, Setup, AskAboutKept, Ready }

@HiltViewModel
class AppViewModel @Inject constructor(private val repository: SolaxRepository) : ViewModel() {
    /** Loading until storage has been read, so the setup screen never flashes. */
    val start: StateFlow<StartState> =
        combine(repository.hasCredentials, repository.keptFromEarlierInstall) { saved, kept ->
            if (!saved) StartState.Setup else if (kept) StartState.AskAboutKept else StartState.Ready
        }.stateIn(viewModelScope, SharingStarted.Eagerly, StartState.Loading)

    val keptError = MutableStateFlow<ApiError?>(null)

    fun useKeptCredentials() {
        viewModelScope.launch {
            keptError.value = (repository.useKeptCredentials() as? ApiResult.Failure)?.error
        }
    }

    fun deleteKeptCredentials() {
        viewModelScope.launch {
            keptError.value = (repository.removeCredentials() as? ApiResult.Failure)?.error
        }
    }
}
