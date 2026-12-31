package com.theveloper.pixelplay.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.theveloper.pixelplay.data.lyrics.ml.LyricsModelStore
import com.theveloper.pixelplay.data.lyrics.ml.LyricsSyncManager
import com.theveloper.pixelplay.data.lyrics.ml.LyricsSyncState
import com.theveloper.pixelplay.data.model.Lyrics
import com.theveloper.pixelplay.data.model.Song
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

@HiltViewModel
class LyricsSyncViewModel @Inject constructor(
    private val manager: LyricsSyncManager,
    private val models: LyricsModelStore,
) : ViewModel() {
    val state: StateFlow<LyricsSyncState> = manager.state

    private val _storedBytes = MutableStateFlow(0L)
    val storedBytes: StateFlow<Long> = _storedBytes.asStateFlow()

    init {
        refreshStoredBytes()
    }

    /** @param lyrics what to time, or null to have the lyrics written from the audio. */
    fun start(song: Song, lyrics: Lyrics?) = manager.start(song, lyrics)

    fun confirmDownload() {
        val request = state.value as? LyricsSyncState.NeedsDownload ?: return
        manager.start(request.song, request.lyrics, mayDownload = true)
    }

    fun cancel() = manager.cancel()

    fun dismiss() = manager.dismiss()

    fun deleteModels() {
        viewModelScope.launch(Dispatchers.IO) {
            manager.deleteModels()
            _storedBytes.value = models.storedBytes()
        }
    }

    private fun refreshStoredBytes() {
        viewModelScope.launch(Dispatchers.IO) { _storedBytes.value = models.storedBytes() }
    }
}
