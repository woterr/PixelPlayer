package com.theveloper.pixelplay.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.theveloper.pixelplay.data.jam.JamLyrics
import com.theveloper.pixelplay.data.jam.JamMode
import com.theveloper.pixelplay.data.jam.JamPlayback
import com.theveloper.pixelplay.data.jam.JamSessionManager
import com.theveloper.pixelplay.data.jam.JamSessionState
import com.theveloper.pixelplay.data.jam.JamTrackRef
import com.theveloper.pixelplay.data.model.Lyrics
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.preferences.FeatureFlagsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class PixelJamViewModel @Inject constructor(
    private val sessionManager: JamSessionManager,
    private val featureFlags: FeatureFlagsRepository,
) : ViewModel() {

    val state: StateFlow<JamSessionState> = sessionManager.state
    val serverTimeOffsetMs: StateFlow<Long> = sessionManager.serverTimeOffsetMs
    val isConfigured: Boolean = sessionManager.isConfigured

    val displayName: StateFlow<String> = sessionManager.displayName
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "Listener")

    val lastCode: StateFlow<String> = sessionManager.lastCode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "")

    val jamEnabled: StateFlow<Boolean> = featureFlags.jamEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    private val _displayNameInput = MutableStateFlow("Listener")
    val displayNameInput: StateFlow<String> = _displayNameInput.asStateFlow()

    private val _joinCode = MutableStateFlow("")
    val joinCode: StateFlow<String> = _joinCode.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    init {
        viewModelScope.launch {
            val saved = sessionManager.displayName.first()
            if (saved.isNotBlank()) _displayNameInput.value = saved
        }
        viewModelScope.launch {
            val code = sessionManager.lastCode.first()
            if (code.isNotBlank() && _joinCode.value.isBlank()) _joinCode.value = code
        }
    }

    fun onDisplayNameChange(value: String) {
        _displayNameInput.value = value.take(32)
    }

    fun onJoinCodeChange(value: String) {
        _joinCode.value = com.theveloper.pixelplay.data.jam.JamCode.normalize(value)
    }

    fun setJoinCode(code: String) {
        _joinCode.value = com.theveloper.pixelplay.data.jam.JamCode.normalize(code)
    }

    fun clearError() {
        _error.value = null
    }

    fun startJam() {
        if (_busy.value) return
        viewModelScope.launch {
            _busy.value = true
            _error.value = null
            val name = _displayNameInput.value.ifBlank { "Host" }
            sessionManager.saveDisplayName(name)
            val collaborative = featureFlags.jamCollaborativeDefault.first()
            val mode = if (collaborative) JamMode.COLLABORATIVE else JamMode.HOST_ONLY
            sessionManager.createRoom(name, mode).onFailure { _error.value = it.message }
            _busy.value = false
        }
    }

    fun joinJam() {
        if (_busy.value) return
        val code = _joinCode.value
        viewModelScope.launch {
            _busy.value = true
            _error.value = null
            val name = _displayNameInput.value.ifBlank { "Listener" }
            sessionManager.saveDisplayName(name)
            sessionManager.joinRoom(code, name).onFailure { _error.value = it.message }
            _busy.value = false
        }
    }

    fun leave() {
        viewModelScope.launch { sessionManager.leaveRoom() }
    }

    fun end() {
        viewModelScope.launch { sessionManager.endRoom() }
    }

    fun addSong(song: Song, playNext: Boolean = false) {
        viewModelScope.launch {
            runCatching { sessionManager.addTrack(song, playNext) }
                .onFailure { _error.value = it.message }
        }
    }

    fun removeQueueItem(itemId: String) {
        viewModelScope.launch { sessionManager.removeTrack(itemId) }
    }

    fun voteSkip(itemId: String) {
        viewModelScope.launch { sessionManager.voteSkip(itemId) }
    }

    fun setMode(mode: JamMode) {
        viewModelScope.launch { sessionManager.setMode(mode) }
    }

    fun transferHost(uid: String) {
        viewModelScope.launch { sessionManager.transferHost(uid) }
    }

    fun publishPlayback(song: Song, positionMs: Long, isPlaying: Boolean) {
        viewModelScope.launch {
            sessionManager.publishPlayback(sessionManager.trackRef(song), positionMs, isPlaying)
        }
    }

    fun publishLyrics(trackKey: String, lyrics: Lyrics) {
        viewModelScope.launch { sessionManager.publishLyrics(trackKey, lyrics) }
    }

    suspend fun resolveTrack(ref: JamTrackRef): Song? = sessionManager.resolveTrack(ref)

    fun expectedPositionMs(playback: JamPlayback): Long = sessionManager.expectedPositionMs(playback)

    fun currentTrackRef(song: Song): JamTrackRef = sessionManager.trackRef(song)

    fun lyricsFor(trackKey: String): JamLyrics? =
        (state.value as? JamSessionState.Active)?.session?.room?.lyrics?.get(trackKey)
}
