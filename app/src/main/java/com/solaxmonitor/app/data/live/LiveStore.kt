package com.solaxmonitor.app.data.live

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class Selection(
    val plantId: String,
    val plantName: String?,
    val inverterSn: String,
    val inverterName: String?,
)

/** The chosen plant and inverter, and the last reading, which is also what offline mode and the widgets show. */
interface LiveStore {
    val selection: Flow<Selection?>
    val snapshot: Flow<LiveSnapshot?>

    /** Also drops the reading that belonged to the previous choice. */
    suspend fun select(selection: Selection)

    /** Ignored if the choice changed, or the credentials were removed, while the reading was on its way. */
    suspend fun saveSnapshot(selection: Selection, snapshot: LiveSnapshot)
}

class DataStoreLiveStore @Inject constructor(private val dataStore: DataStore<Preferences>) : LiveStore {
    override val selection = dataStore.data.map { it.read<Selection>(SELECTION) }.distinctUntilChanged()
    override val snapshot = dataStore.data.map { it.read<LiveSnapshot>(SNAPSHOT) }.distinctUntilChanged()

    override suspend fun select(selection: Selection) {
        dataStore.edit {
            it.forgetPlant()
            it[SELECTION] = Json.encodeToString(selection)
        }
    }

    override suspend fun saveSnapshot(selection: Selection, snapshot: LiveSnapshot) {
        dataStore.edit {
            if (it.read<Selection>(SELECTION) == selection) it[SNAPSHOT] = Json.encodeToString(snapshot)
        }
    }

    // A value written by an older version of the app counts as missing.
    private inline fun <reified T> Preferences.read(key: Preferences.Key<String>): T? =
        this[key]?.let { runCatching { Json.decodeFromString<T>(it) }.getOrNull() }
}

/** Used in the same write that replaces or removes the credentials, so no plant data outlives them. */
fun MutablePreferences.forgetPlant() {
    remove(SELECTION)
    remove(SNAPSHOT)
}

private val SELECTION = stringPreferencesKey("selection")
private val SNAPSHOT = stringPreferencesKey("snapshot")
