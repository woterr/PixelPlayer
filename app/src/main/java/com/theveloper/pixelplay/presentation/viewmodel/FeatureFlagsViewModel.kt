package com.theveloper.pixelplay.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.theveloper.pixelplay.data.preferences.FeatureFlagsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class FeatureFlagsViewModel @Inject constructor(
    private val repository: FeatureFlagsRepository,
) : ViewModel() {

    val jamEnabled: StateFlow<Boolean> = repository.jamEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)
    val lyricsWordAlignment: StateFlow<Boolean> = repository.lyricsWordAlignment
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)
    val lyricsTapToSync: StateFlow<Boolean> = repository.lyricsTapToSync
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)
    val statsShareCards: StateFlow<Boolean> = repository.statsShareCards
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    fun setJamEnabled(enabled: Boolean) {
        viewModelScope.launch { repository.setJamEnabled(enabled) }
    }

    fun setLyricsWordAlignment(enabled: Boolean) {
        viewModelScope.launch { repository.setLyricsWordAlignment(enabled) }
    }

    fun setLyricsTapToSync(enabled: Boolean) {
        viewModelScope.launch { repository.setLyricsTapToSync(enabled) }
    }

    fun setStatsShareCards(enabled: Boolean) {
        viewModelScope.launch { repository.setStatsShareCards(enabled) }
    }
}
