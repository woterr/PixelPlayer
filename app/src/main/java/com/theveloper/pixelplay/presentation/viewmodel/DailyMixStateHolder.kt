package com.theveloper.pixelplay.presentation.viewmodel

import com.theveloper.pixelplay.data.DailyMixManager
import com.theveloper.pixelplay.data.mix.DailyMixRepository
import com.theveloper.pixelplay.data.mix.TodaysMix
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.youtube.YouTubeRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/** Today's mix for the screens. What is in it is decided by [DailyMixRepository]. */
@Singleton
class DailyMixStateHolder @Inject constructor(
    private val dailyMixManager: DailyMixManager,
    private val repository: DailyMixRepository,
    private val youTubeRepository: YouTubeRepository,
) {
    private var scope: CoroutineScope? = null

    private val _mix = MutableStateFlow<TodaysMix?>(null)
    val mix: StateFlow<TodaysMix?> = _mix.asStateFlow()

    private val _songs = MutableStateFlow<ImmutableList<Song>>(persistentListOf())
    val dailyMixSongs: StateFlow<ImmutableList<Song>> = _songs.asStateFlow()

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    fun initialize(coroutineScope: CoroutineScope) {
        scope = coroutineScope
        coroutineScope.launch {
            combine(youTubeRepository.connection, youTubeRepository.homeMixEnabled) { connection, on -> connection.isConnected && on }
                .distinctUntilChanged()
                .drop(1)
                .collect { load(another = true) }
        }
    }

    /** Shows the saved mix at once, whatever day it is from. */
    fun loadPersistedDailyMix() {
        scope?.launch {
            val saved = repository.current()
            if (_mix.value == null) show(saved)
        }
    }

    /** Makes the mix of a new day; does nothing while there is one for today. */
    fun checkAndUpdateIfNeeded(libraryChanged: Boolean = false) {
        scope?.launch { load(libraryChanged = libraryChanged) }
    }

    /** Another mix for today. */
    fun forceUpdate() {
        scope?.launch {
            _isRefreshing.value = true
            try {
                load(another = true)
            } finally {
                _isRefreshing.value = false
            }
        }
    }

    private suspend fun load(another: Boolean = false, libraryChanged: Boolean = false) {
        repository.today(another, libraryChanged, onDraft = { if (_mix.value == null) show(it) })?.let(::show)
    }

    private fun show(mix: TodaysMix?) {
        _mix.value = mix
        _songs.value = mix?.songs.orEmpty().toImmutableList()
    }

    fun removeFromDailyMix(songId: String) {
        _mix.value?.let { mix -> show(mix.copy(picks = mix.picks.filterNot { it.song.id == songId })) }
        scope?.launch { repository.remove(songId) }
    }

    /** A mix made on request, by the AI. It stays for the rest of the day. */
    fun setDailyMixSongs(songs: List<Song>) {
        scope?.launch { show(repository.replace(songs)) }
    }

    /** Songs for the AI to choose from. */
    suspend fun getCandidatePool(allSongs: List<Song>, favoriteIds: Set<String>, maxSize: Int = 100): List<Song> =
        dailyMixManager.generateDailyMix(allSongs, favoriteIds, maxSize)

    fun onCleared() {
        scope = null
    }
}
