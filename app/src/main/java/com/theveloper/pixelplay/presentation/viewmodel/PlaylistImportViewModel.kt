package com.theveloper.pixelplay.presentation.viewmodel

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.theveloper.pixelplay.data.playlist.imports.PlaylistImporter
import com.theveloper.pixelplay.data.playlist.imports.SpotifyClient
import com.theveloper.pixelplay.data.playlist.imports.SpotifyPlaylist
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import timber.log.Timber

@HiltViewModel
class PlaylistImportViewModel @Inject constructor(
    private val spotify: SpotifyClient,
    private val importer: PlaylistImporter,
) : ViewModel() {
    val state = importer.state
    val clientId: StateFlow<String> = spotify.clientId.stateIn(viewModelScope, SharingStarted.Eagerly, "")
    val isConnected: StateFlow<Boolean> = spotify.isConnected.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /** Null while loading. */
    private val _playlists = MutableStateFlow<List<SpotifyPlaylist>?>(null)
    val playlists: StateFlow<List<SpotifyPlaylist>?> = _playlists.asStateFlow()

    private val _loadFailed = MutableStateFlow(false)
    val loadFailed: StateFlow<Boolean> = _loadFailed.asStateFlow()

    init {
        importer.reset()
        viewModelScope.launch { spotify.isConnected.collectLatest { if (it) load() } }
    }

    fun reload() {
        viewModelScope.launch { load() }
    }

    private suspend fun load() {
        _playlists.value = null
        _loadFailed.value = false
        try {
            _playlists.value = spotify.ownPlaylists()
        } catch (e: IOException) {
            Timber.w(e, "Could not load Spotify playlists")
            _loadFailed.value = true
        }
    }

    fun connect(clientId: String, open: (Uri) -> Unit) {
        viewModelScope.launch { open(spotify.loginPage(clientId)) }
    }

    fun disconnect() {
        viewModelScope.launch { spotify.disconnect() }
    }

    fun import(chosen: List<SpotifyPlaylist>) = importer.importSpotify(chosen)
    fun importFile(file: Uri) = importer.importFile(file)
    fun cancel() = importer.cancel()
    fun dismissResult() = importer.reset()
}
