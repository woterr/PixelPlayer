package com.theveloper.pixelplay.data.mix

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first

/** Songs skipped so soon that they are not in the listening history. Only the mix looks at them. */
@Singleton
class SkipLog @Inject constructor(private val dataStore: DataStore<Preferences>) {

    suspend fun add(songId: String, at: Long) {
        dataStore.edit { it[KEY] = (parse(it[KEY]) + Listen(songId, at, 0)).takeLast(KEPT).joinToString("\n") { skip -> "${skip.at} ${skip.songId}" } }
    }

    suspend fun all(): List<Listen> = parse(dataStore.data.first()[KEY])

    private fun parse(text: String?): List<Listen> = text.orEmpty().lines().mapNotNull { line ->
        val at = line.substringBefore(' ').toLongOrNull() ?: return@mapNotNull null
        Listen(line.substringAfter(' '), at, 0)
    }

    private companion object {
        val KEY = stringPreferencesKey("early_skips")
        const val KEPT = 300
    }
}
