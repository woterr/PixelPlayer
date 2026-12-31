package com.theveloper.pixelplay.data.preferences

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

@Singleton
class DesignPreferences @Inject constructor(private val dataStore: DataStore<Preferences>) {
    val design: Flow<Design> = dataStore.data.map { stored ->
        Design(
            theme = DesignTheme.decode(stored[THEME]) ?: DesignTheme(),
            enabled = DesignEffect.entries.filterTo(mutableSetOf()) { stored[key(it)] ?: it.default },
        )
    }.distinctUntilChanged()

    val presets: Flow<List<ThemePreset>> = dataStore.data.map { presets(it) }.distinctUntilChanged()

    /** Ids from [NewSettings] whose dot is gone. */
    val seen: Flow<Set<String>> = dataStore.data.map { it[SEEN].orEmpty() }.distinctUntilChanged()

    suspend fun setTheme(theme: DesignTheme) {
        dataStore.edit { it[THEME] = theme.encode() }
    }

    suspend fun setEffect(effect: DesignEffect, on: Boolean) {
        dataStore.edit { it[key(effect)] = on }
    }

    suspend fun setAllEffects(on: Boolean) {
        dataStore.edit { stored -> DesignEffect.entries.forEach { stored[key(it)] = on } }
    }

    /** Replaces the preset with the same name. */
    suspend fun savePreset(preset: ThemePreset) {
        val name = preset.name.replace('\n', ' ').trim()
        dataStore.edit { stored ->
            store(stored, presets(stored).filterNot { it.name == name } + preset.copy(name = name))
        }
    }

    suspend fun removePreset(name: String) {
        dataStore.edit { stored -> store(stored, presets(stored).filterNot { it.name == name }) }
    }

    suspend fun markSeen(ids: Set<String>) {
        dataStore.edit { it[SEEN] = it[SEEN].orEmpty() + ids }
    }

    // One preset per line, the code first: a code has no spaces, a name can have anything else.
    private fun presets(stored: Preferences): List<ThemePreset> = stored[PRESETS].orEmpty().lines().mapNotNull { line ->
        DesignTheme.decode(line.substringBefore(' '))?.let { ThemePreset(line.substringAfter(' ', ""), it) }
    }

    private fun store(stored: androidx.datastore.preferences.core.MutablePreferences, presets: List<ThemePreset>) {
        stored[PRESETS] = presets.joinToString("\n") { "${it.theme.encode()} ${it.name}" }
    }

    private fun key(effect: DesignEffect) = booleanPreferencesKey("design_effect_${effect.id}")

    private companion object {
        val THEME = stringPreferencesKey("design_theme")
        val PRESETS = stringPreferencesKey("design_presets")
        val SEEN = stringSetPreferencesKey("design_seen")
    }
}
