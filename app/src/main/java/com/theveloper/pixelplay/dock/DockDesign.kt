package com.theveloper.pixelplay.dock

import androidx.annotation.StringRes
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.theveloper.pixelplay.R
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

enum class DockDesign(val id: String, @StringRes val title: Int, @StringRes val text: Int) {
    AURORA("aurora", R.string.dock_aurora, R.string.dock_aurora_text),
    POSTER("poster", R.string.dock_poster, R.string.dock_poster_text),
    TURNTABLE("turntable", R.string.dock_turntable, R.string.dock_turntable_text),
    STAGE("stage", R.string.dock_stage, R.string.dock_stage_text),
    NIGHT("night", R.string.dock_night, R.string.dock_night_text);

    /** The design [steps] further, around the end. */
    fun step(steps: Int): DockDesign = entries[(ordinal + steps).mod(entries.size)]
}

@Singleton
class DockPreferences @Inject constructor(private val dataStore: DataStore<Preferences>) {
    val design: Flow<DockDesign> = dataStore.data
        .map { stored -> DockDesign.entries.find { it.id == stored[DESIGN] } ?: DockDesign.AURORA }
        .distinctUntilChanged()

    suspend fun save(design: DockDesign) {
        dataStore.edit { it[DESIGN] = design.id }
    }

    private companion object {
        val DESIGN = stringPreferencesKey("dock_design")
    }
}
