package com.solaxmonitor.app.ui.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.solaxmonitor.app.data.DisplaySettings
import com.solaxmonitor.app.data.DisplaySettingsStore
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class FlowSettingsViewModel @Inject constructor(private val store: DisplaySettingsStore) : ViewModel() {
    /** Null until storage has been read. */
    val settings: StateFlow<DisplaySettings?> =
        store.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    var failed by mutableStateOf(false)
        private set

    fun update(change: (DisplaySettings) -> DisplaySettings) {
        viewModelScope.launch {
            failed = try {
                store.update(change)
                false
            } catch (_: IOException) {
                true
            }
        }
    }
}
