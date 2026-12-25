package com.solaxmonitor.app.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.solaxmonitor.app.data.audit.AuditEvent
import com.solaxmonitor.app.data.audit.AuditLog
import com.solaxmonitor.app.data.live.WorkMode
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

enum class Priority { SelfUse, BatteryFirst, LoadFirst }

enum class ChargeSource { PvOnly, PvThenGrid, PvAndGrid }

/**
 * Choices for this app only. SolaX does not report how the inverter is set, so the owner can note it here.
 * Nothing is ever sent to the inverter.
 */
@Serializable
data class DisplaySettings(
    val liveFlow: Boolean = true,
    /** How often to look for a new reading once one is due. */
    val checkSeconds: Int = 10,
    val workMode: WorkMode? = null,
    val priority: Priority? = null,
    val chargeSource: ChargeSource? = null,
    val backToGridPercent: Int? = null,
) {
    /**
     * With PV as the only charge source, PV is counted for the battery first. If the reading shows more charging than
     * PV, the rest still counts as grid: what was measured is worth more than a noted setting.
     */
    val batteryFirst: Boolean get() = priority == Priority.BatteryFirst || chargeSource == ChargeSource.PvOnly
}

class DisplaySettingsStore @Inject constructor(
    private val dataStore: DataStore<Preferences>,
    private val audit: AuditLog,
) {
    val settings: Flow<DisplaySettings> = dataStore.data.map { it.read() }.distinctUntilChanged()

    suspend fun update(change: (DisplaySettings) -> DisplaySettings) {
        dataStore.edit { it[KEY] = Json.encodeToString(change(it.read())) }
        audit.record(AuditEvent.SettingsChanged)
    }

    private fun Preferences.read() = parseDisplaySettings(this[KEY])

    companion object {
        val CHECK_SECONDS = listOf(10, 20, 30)
        private val KEY = stringPreferencesKey("display")
    }
}

/** Damaged settings, or ones written by a different version of the app, count as missing. */
internal fun parseDisplaySettings(json: String?): DisplaySettings {
    val saved = json?.let { runCatching { Json.decodeFromString<DisplaySettings>(it) }.getOrNull() } ?: DisplaySettings()
    // Any other interval could send requests without a break.
    return if (saved.checkSeconds in DisplaySettingsStore.CHECK_SECONDS) saved else saved.copy(checkSeconds = 10)
}
