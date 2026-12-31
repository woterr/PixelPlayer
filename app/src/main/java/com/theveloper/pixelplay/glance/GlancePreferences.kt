package com.theveloper.pixelplay.glance

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

data class GlanceOptions(
    /** The cover keeps turning. Off, it only moves when the song changes. */
    val moving: Boolean = true,
    val showTitle: Boolean = true,
    /** Where the middle of the cover is, in percent of the screen height. */
    val heightPercent: Int = 50,
    /** Width of the cover, in percent of the screen width. */
    val sizePercent: Int = 46,
)

/** Whether the glance is on at all is Android's accessibility switch, see [GlanceService.isOn]. */
@Singleton
class GlancePreferences @Inject constructor(private val dataStore: DataStore<Preferences>) {
    val options: Flow<GlanceOptions> = dataStore.data.map { stored ->
        val usual = GlanceOptions()
        GlanceOptions(
            moving = stored[MOVING] ?: usual.moving,
            showTitle = stored[TITLE] ?: usual.showTitle,
            heightPercent = stored[HEIGHT] ?: usual.heightPercent,
            sizePercent = stored[SIZE] ?: usual.sizePercent,
        )
    }.distinctUntilChanged()

    suspend fun save(options: GlanceOptions) {
        dataStore.edit {
            it[MOVING] = options.moving
            it[TITLE] = options.showTitle
            it[HEIGHT] = options.heightPercent
            it[SIZE] = options.sizePercent
        }
    }

    private companion object {
        val MOVING = booleanPreferencesKey("glance_moving")
        val TITLE = booleanPreferencesKey("glance_title")
        val HEIGHT = intPreferencesKey("glance_height")
        val SIZE = intPreferencesKey("glance_size")
    }
}
