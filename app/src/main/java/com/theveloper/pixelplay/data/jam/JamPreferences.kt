package com.theveloper.pixelplay.data.jam

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

@Singleton
class JamPreferences @Inject constructor(
    private val dataStore: DataStore<Preferences>,
) {
    private object Keys {
        val DISPLAY_NAME = stringPreferencesKey("jam_display_name")
        val LAST_CODE = stringPreferencesKey("jam_last_code")
    }

    val displayName: Flow<String> =
        dataStore.data.map { it[Keys.DISPLAY_NAME]?.takeIf(String::isNotBlank) ?: "Listener" }

    val lastCode: Flow<String> =
        dataStore.data.map { it[Keys.LAST_CODE].orEmpty() }

    suspend fun setDisplayName(name: String) {
        val clean = name.trim().take(32)
        dataStore.edit { it[Keys.DISPLAY_NAME] = clean }
    }

    suspend fun setLastCode(code: String) {
        dataStore.edit { it[Keys.LAST_CODE] = JamCode.normalize(code) }
    }
}
