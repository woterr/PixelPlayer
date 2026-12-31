package com.theveloper.pixelplay.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.theveloper.pixelplay.data.playback.PlaybackExtras
import com.theveloper.pixelplay.data.playback.PlaybackExtrasPreferences
import com.theveloper.pixelplay.data.playback.StreamCache
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class PlaybackExtrasViewModel @Inject constructor(
    private val preferences: PlaybackExtrasPreferences,
    private val streamCache: StreamCache,
) : ViewModel() {
    val extras: StateFlow<PlaybackExtras> =
        preferences.extras.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PlaybackExtras())

    private val _cacheBytes = MutableStateFlow(0L)
    val cacheBytes: StateFlow<Long> = _cacheBytes.asStateFlow()

    init {
        viewModelScope.launch(Dispatchers.IO) { _cacheBytes.value = streamCache.usedBytes() }
    }

    fun update(change: (PlaybackExtras) -> PlaybackExtras) {
        viewModelScope.launch { preferences.update(change) }
    }

    fun clearCache() {
        viewModelScope.launch(Dispatchers.IO) {
            streamCache.clear()
            _cacheBytes.value = streamCache.usedBytes()
        }
    }
}
