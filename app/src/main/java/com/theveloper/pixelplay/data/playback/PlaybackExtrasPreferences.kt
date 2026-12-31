package com.theveloper.pixelplay.data.playback

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

data class PlaybackExtras(
    /** Keep playing similar songs once the queue runs out. */
    val autoplayRadio: Boolean = true,
    /** Stores streamed songs on the device; 0 turns the cache off. */
    val streamCacheMb: Int = DEFAULT_CACHE_MB,
    /** On mobile data only the first seconds of the next song are fetched ahead. */
    val preloadFullyOnMobileData: Boolean = false,
    val skipSilence: Boolean = false,
    val speed: Float = 1f,
    val pitch: Float = 1f,
    val sponsorBlock: Boolean = false,
    val musicHaptics: Boolean = false,
    /** How strong they are, up to 1. */
    val hapticStrength: Float = 1f,
) {
    companion object {
        const val DEFAULT_CACHE_MB = 512
        val SPEED_RANGE = 0.5f..2f
        val PITCH_RANGE = 0.5f..2f
        val HAPTIC_RANGE = 0.1f..1f
    }
}

@Singleton
class PlaybackExtrasPreferences @Inject constructor(
    private val dataStore: DataStore<Preferences>,
) {
    val extras: Flow<PlaybackExtras> = dataStore.data.map(::read).distinctUntilChanged()

    suspend fun update(change: (PlaybackExtras) -> PlaybackExtras) {
        dataStore.edit { prefs ->
            val next = change(read(prefs))
            prefs[AUTOPLAY] = next.autoplayRadio
            prefs[CACHE_MB] = next.streamCacheMb
            prefs[PRELOAD_MOBILE] = next.preloadFullyOnMobileData
            prefs[SKIP_SILENCE] = next.skipSilence
            prefs[SPEED] = next.speed.coerceIn(PlaybackExtras.SPEED_RANGE)
            prefs[PITCH] = next.pitch.coerceIn(PlaybackExtras.PITCH_RANGE)
            prefs[SPONSOR_BLOCK] = next.sponsorBlock
            prefs[HAPTICS] = next.musicHaptics
            prefs[HAPTIC_STRENGTH] = next.hapticStrength.coerceIn(PlaybackExtras.HAPTIC_RANGE)
        }
    }

    private fun read(prefs: Preferences) = PlaybackExtras(
        autoplayRadio = prefs[AUTOPLAY] ?: true,
        streamCacheMb = prefs[CACHE_MB] ?: PlaybackExtras.DEFAULT_CACHE_MB,
        preloadFullyOnMobileData = prefs[PRELOAD_MOBILE] ?: false,
        skipSilence = prefs[SKIP_SILENCE] ?: false,
        speed = prefs[SPEED] ?: 1f,
        pitch = prefs[PITCH] ?: 1f,
        sponsorBlock = prefs[SPONSOR_BLOCK] ?: false,
        musicHaptics = prefs[HAPTICS] ?: false,
        hapticStrength = prefs[HAPTIC_STRENGTH] ?: 1f,
    )

    private companion object {
        val AUTOPLAY = booleanPreferencesKey("extras_autoplay_radio")
        val CACHE_MB = intPreferencesKey("extras_stream_cache_mb")
        val PRELOAD_MOBILE = booleanPreferencesKey("extras_preload_mobile_data")
        val SKIP_SILENCE = booleanPreferencesKey("extras_skip_silence")
        val SPEED = floatPreferencesKey("extras_speed")
        val PITCH = floatPreferencesKey("extras_pitch")
        val SPONSOR_BLOCK = booleanPreferencesKey("extras_sponsor_block")
        val HAPTICS = booleanPreferencesKey("extras_music_haptics")
        val HAPTIC_STRENGTH = floatPreferencesKey("extras_haptic_strength")
    }
}
