package com.theveloper.pixelplay.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.repository.MusicRepository
import com.theveloper.pixelplay.data.stats.PlaybackStatsRepository
import com.theveloper.pixelplay.presentation.model.collectRecentlyPlayedSongIds
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * The drum's sources that nothing else keeps in memory. Each is read once: a list that
 * changed while the drum turns would reshuffle it under the finger. Null means loading.
 */
@HiltViewModel
class SpinViewModel @Inject constructor(
    private val musicRepository: MusicRepository,
    private val stats: PlaybackStatsRepository,
) : ViewModel() {
    private val _liked = MutableStateFlow<ImmutableList<Song>?>(null)
    val liked: StateFlow<ImmutableList<Song>?> = _liked.asStateFlow()

    private val _recent = MutableStateFlow<ImmutableList<Song>?>(null)
    val recent: StateFlow<ImmutableList<Song>?> = _recent.asStateFlow()

    init {
        viewModelScope.launch { _liked.value = musicRepository.getFavoriteSongsOnce().shuffled().toImmutableList() }
        viewModelScope.launch {
            val ids = collectRecentlyPlayedSongIds(stats.loadPlaybackHistory(), maxItems = 60)
            _recent.value = (if (ids.isEmpty()) emptyList() else musicRepository.getSongsByIds(ids).first()).toImmutableList()
        }
    }
}
