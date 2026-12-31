package com.theveloper.pixelplay.data.preferences

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Local, typed rollout flags. Deliberately not remote-config driven: Jam and
 * lyric alignment need to be switchable in a development build without a
 * backend round trip.
 */
@Singleton
class FeatureFlagsRepository @Inject constructor(
    private val dataStore: DataStore<Preferences>,
) {
    private object Keys {
        val JAM_ENABLED = booleanPreferencesKey("feature_jam_enabled")
        val JAM_COLLABORATIVE_DEFAULT = booleanPreferencesKey("feature_jam_collaborative_default")
        val JAM_SAFE_QUEUE = booleanPreferencesKey("feature_jam_safe_queue")
        val LYRICS_WORD_ALIGNMENT = booleanPreferencesKey("feature_lyrics_word_alignment")
        val LYRICS_TAP_TO_SYNC = booleanPreferencesKey("feature_lyrics_tap_to_sync")
        val SHARED_TRANSITIONS = booleanPreferencesKey("feature_shared_transitions")
        val STATS_SHARE_CARDS = booleanPreferencesKey("feature_stats_share_cards")
    }

    val jamEnabled: Flow<Boolean> =
        dataStore.data.map { JAM_AVAILABLE && (it[Keys.JAM_ENABLED] ?: true) }
    val jamCollaborativeDefault: Flow<Boolean> =
        dataStore.data.map { it[Keys.JAM_COLLABORATIVE_DEFAULT] ?: true }
    val jamSafeQueue: Flow<Boolean> = dataStore.data.map { it[Keys.JAM_SAFE_QUEUE] ?: false }
    val lyricsWordAlignment: Flow<Boolean> =
        dataStore.data.map { it[Keys.LYRICS_WORD_ALIGNMENT] ?: true }
    val lyricsTapToSync: Flow<Boolean> = dataStore.data.map { it[Keys.LYRICS_TAP_TO_SYNC] ?: true }
    val sharedTransitions: Flow<Boolean> = dataStore.data.map { it[Keys.SHARED_TRANSITIONS] ?: false }
    val statsShareCards: Flow<Boolean> = dataStore.data.map { it[Keys.STATS_SHARE_CARDS] ?: true }

    suspend fun setJamEnabled(enabled: Boolean) = dataStore.edit { it[Keys.JAM_ENABLED] = enabled }
    suspend fun setJamCollaborativeDefault(enabled: Boolean) =
        dataStore.edit { it[Keys.JAM_COLLABORATIVE_DEFAULT] = enabled }
    suspend fun setJamSafeQueue(enabled: Boolean) =
        dataStore.edit { it[Keys.JAM_SAFE_QUEUE] = enabled }
    suspend fun setLyricsWordAlignment(enabled: Boolean) =
        dataStore.edit { it[Keys.LYRICS_WORD_ALIGNMENT] = enabled }
    suspend fun setLyricsTapToSync(enabled: Boolean) =
        dataStore.edit { it[Keys.LYRICS_TAP_TO_SYNC] = enabled }
    suspend fun setSharedTransitions(enabled: Boolean) =
        dataStore.edit { it[Keys.SHARED_TRANSITIONS] = enabled }
    suspend fun setStatsShareCards(enabled: Boolean) =
        dataStore.edit { it[Keys.STATS_SHARE_CARDS] = enabled }

    companion object {
        /** Pixel Jam is unfinished. While false, no screen, link or voice command offers it. */
        const val JAM_AVAILABLE = false
    }
}
