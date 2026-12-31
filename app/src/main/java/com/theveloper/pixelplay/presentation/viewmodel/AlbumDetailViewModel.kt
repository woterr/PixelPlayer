package com.theveloper.pixelplay.presentation.viewmodel

import com.theveloper.pixelplay.ui.effects.TappedAlbum
import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.theveloper.pixelplay.data.model.Album
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.repository.MusicRepository // Importar MusicRepository
import com.theveloper.pixelplay.data.youtube.YouTubeRepository
import com.theveloper.pixelplay.R
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class AlbumDetailUiState(
    val album: Album? = null,
    val songs: List<Song> = emptyList(),
    val isLoading: Boolean = false,
    val error: String? = null
)

@HiltViewModel
class AlbumDetailViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val musicRepository: MusicRepository,
    private val youTubeRepository: YouTubeRepository,
    savedStateHandle: SavedStateHandle
) : ViewModel() {

    private val _uiState = MutableStateFlow(AlbumDetailUiState())
    val uiState: StateFlow<AlbumDetailUiState> = _uiState.asStateFlow()

    init {
        val albumIdString: String? = savedStateHandle.get("albumId")
        if (albumIdString != null) {
            val albumId = albumIdString.toLongOrNull()
            if (albumId != null) {
                TappedAlbum.take(albumId)?.let { tapped -> _uiState.value = AlbumDetailUiState(album = tapped, isLoading = true) }
                val songId: String? = savedStateHandle["songId"]
                if (albumId == YouTubeRepository.UNKNOWN_ALBUM_ID && songId != null) loadAlbumOf(songId) else loadAlbumData(albumId)
            } else {
                _uiState.update { it.copy(error = context.getString(R.string.album_detail_invalid_id), isLoading = false) }
            }
        } else {
            _uiState.update { it.copy(error = context.getString(R.string.album_detail_id_not_found), isLoading = false) }
        }
    }

    /** For a song that came without an album. */
    private fun loadAlbumOf(songId: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }
            val song = youTubeRepository.shownSong(songId) ?: musicRepository.getSong(songId).first()
            _uiState.value = if (song == null) {
                AlbumDetailUiState(error = context.getString(R.string.album_detail_not_found))
            } else {
                youTubeRepository.albumOf(song).let { AlbumDetailUiState(album = it.album, songs = it.songs) }
            }
        }
    }

    private fun loadAlbumData(id: Long) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }
            try {
                val saved = combine(
                    musicRepository.getAlbumById(id),
                    musicRepository.getSongsForAlbum(id),
                ) { album, songs -> album to songs }

                (if (YouTubeRepository.isYouTubeAlbumId(id)) youTubeAlbum(id, saved.first()) else saved).map { (album, songs) ->
                    if (album != null) {
                        AlbumDetailUiState(
                            album = album,
                            songs = songs.sortedWith(
                                compareBy<Song> { it.discNumber ?: 1 }
                                    .thenBy { if (it.trackNumber > 0) it.trackNumber else Int.MAX_VALUE }
                                    .thenBy { it.title.lowercase() }
                            ),
                            isLoading = false
                        )
                    } else {
                        AlbumDetailUiState(
                            error = context.getString(R.string.album_detail_not_found),
                            isLoading = false
                        )
                    }
                }
                    .catch { e ->
                        emit(
                            AlbumDetailUiState(
                                error = context.getString(R.string.album_detail_error_loading_album, e.localizedMessage ?: ""),
                                isLoading = false
                            )
                        )
                    }
                    .collect { newState ->
                        _uiState.value = newState
                    }

            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        error = context.getString(R.string.album_detail_error_loading_album, e.localizedMessage ?: ""),
                        isLoading = false
                    )
                }
            }
        }
    }

    /** The saved rows hold only the songs that were liked or put in a playlist, so the full album wins. */
    private fun youTubeAlbum(id: Long, saved: Pair<Album?, List<Song>>): Flow<Pair<Album?, List<Song>>> = flow {
        val (album, songs) = saved
        val hasSaved = album != null && songs.isNotEmpty()
        if (hasSaved) emit(saved)
        val page = try {
            youTubeRepository.albumPage(id, album?.title, album?.artist)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (hasSaved) return@flow
            throw e
        }
        when {
            page != null -> emit(page.album to page.songs)
            !hasSaved -> emit(null to emptyList())
        }
    }

    fun update(songs: List<Song>) {
        _uiState.update {
            it.copy(
                isLoading = false,
                songs = songs
            )
        }
    }
}
