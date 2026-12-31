package com.theveloper.pixelplay.presentation.viewmodel

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.model.Artist
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.repository.ArtistImageRepository
import com.theveloper.pixelplay.data.repository.MusicRepository
import com.theveloper.pixelplay.data.youtube.YouTubeCollection
import com.theveloper.pixelplay.data.youtube.YouTubeRepository
import com.theveloper.pixelplay.presentation.navigation.Screen
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Holds the full UI state for ArtistDetailScreen.
 *
 * [effectiveImageUrl] is the resolved image to display (custom takes priority over Deezer).
 * It is updated after artist data loads and again whenever the user changes the custom image.
 */
data class ArtistDetailUiState(
    val artist: Artist? = null,
    val songs: List<Song> = emptyList(),
    /** From the library only. */
    val albumSections: List<ArtistAlbumSection> = emptyList(),
    val page: YouTubeRepository.ArtistPage? = null,
    val topSongs: List<Song> = emptyList(),
    val isPageLoading: Boolean = false,
    /** YouTube Music could not be reached, so only the library is shown. */
    val isPageUnreachable: Boolean = false,
    val effectiveImageUrl: String? = null,
    val isLoading: Boolean = false,
    val error: String? = null
)

@Immutable
data class ArtistAlbumSection(
    val albumId: Long,
    val title: String,
    val year: Int?,
    val albumArtUriString: String?,
    val songs: List<Song>
)

@HiltViewModel
class ArtistDetailViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val musicRepository: MusicRepository,
    private val artistImageRepository: ArtistImageRepository,
    private val youTubeRepository: YouTubeRepository,
    val themeStateHolder: ThemeStateHolder,
    savedStateHandle: SavedStateHandle
) : ViewModel() {

    private val _uiState = MutableStateFlow(ArtistDetailUiState())
    val uiState: StateFlow<ArtistDetailUiState> = _uiState.asStateFlow()

    /**
     * Pre-warmed color scheme for the current artist image.
     * This is populated synchronously (from the processor's LRU/DB cache) before [uiState]
     * marks [ArtistDetailUiState.isLoading] = false, so the screen has the correct palette
     * on its very first composition — no flash from system colors.
     *
     * Consumers should read this directly instead of calling [ThemeStateHolder.getAlbumColorSchemeFlow]
     * in order to avoid the initial-null-emission that causes the flash.
     */
    private val _artistColorScheme = MutableStateFlow<ColorSchemePair?>(null)
    val artistColorScheme: StateFlow<ColorSchemePair?> = _artistColorScheme.asStateFlow()

    init {
        savedStateHandle.getStateFlow<String?>("artistId", null)
            .onEach { idString ->
                if (idString != null) {
                    val artistId = idString.toLongOrNull()
                    if (artistId != null) {
                        loadArtistData(artistId)
                    } else {
                        _uiState.update { it.copy(error = context.getString(R.string.artist_detail_invalid_id), isLoading = false) }
                    }
                } else {
                    _uiState.update { it.copy(error = context.getString(R.string.artist_detail_id_not_found), isLoading = false) }
                }
            }
            .launchIn(viewModelScope)
    }

    private var currentLoadJob: Job? = null

    fun retry() {
        _uiState.value.artist?.let { loadArtistData(it.id) }
    }

    private fun loadArtistData(id: Long) {
        currentLoadJob?.cancel()
        currentLoadJob = viewModelScope.launch {
            Log.d("ArtistDebug", "loadArtistData: id=$id")
            // What is on the screen stays there while the rest is tried again.
            _uiState.update { it.copy(isLoading = it.artist?.id != id, error = null) }
            val isYouTube = YouTubeRepository.isYouTubeArtistId(id)
            try {
                val saved = combine(
                    musicRepository.getArtistById(id),
                    musicRepository.getSongsForArtist(id),
                ) { artist, songs -> artist to songs }

                combine(saved, pageOf(id, saved)) { (artist, songs), page -> Triple(artist, songs, page) }
                    .collect { (saved, songs, remote) ->
                        val page = remote.page
                        val artist = saved ?: page?.artist
                        if (artist == null) {
                            if (!remote.isLoading) {
                                val error = remote.error
                                _uiState.update {
                                    it.copy(
                                        error = if (error == null) context.getString(R.string.artist_detail_not_found)
                                        else context.getString(R.string.artist_error_loading_artist, error.localizedMessage ?: ""),
                                        isLoading = false,
                                    )
                                }
                            }
                            return@collect
                        }

                        val albumSections = buildAlbumSections(songs, context.getString(R.string.artist_songs_without_album))
                        val listed = remote.songs.mapTo(HashSet()) { it.id }
                        // Someone from the library is played from the library.
                        val allSongs = if (isYouTube) remote.songs + songs.filterNot { it.id in listed }
                        else albumSections.flatMap { it.songs }

                        // Their own page has the right picture; the search by name behind the other may find a namesake.
                        val pageImage = page?.artist?.imageUrl
                        val effectiveUrl = pageImage.takeIf { isYouTube && artist.customImageUri.isNullOrBlank() } ?: try {
                            artistImageRepository.getEffectiveArtistImageUrl(artistId = artist.id, artistName = artist.name)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Log.w("ArtistDebug", "Failed to resolve effective artist image: ${e.message}")
                            artist.effectiveImageUrl
                        }.takeUnless { it.isNullOrBlank() } ?: pageImage

                        // The colors are ready before the page shows, so it does not flash in other ones.
                        val newScheme = if (!effectiveUrl.isNullOrBlank()) {
                            try {
                                themeStateHolder.getOrGenerateColorScheme(effectiveUrl)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                Log.w("ArtistDebug", "Color scheme pre-warm failed: ${e.message}")
                                null
                            }
                        } else null

                        _artistColorScheme.value = newScheme
                        _uiState.value = ArtistDetailUiState(
                            artist = artist.copy(
                                imageUrl = if (artist.customImageUri.isNullOrBlank()) effectiveUrl else artist.imageUrl
                            ),
                            songs = allSongs,
                            albumSections = albumSections,
                            page = page,
                            topSongs = remote.songs,
                            isPageLoading = remote.isLoading,
                            isPageUnreachable = remote.error != null,
                            effectiveImageUrl = effectiveUrl,
                            isLoading = false
                        )
                    }

            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        error = context.getString(R.string.artist_error_loading_artist, e.localizedMessage ?: ""),
                        isLoading = false
                    )
                }
            }
        }
    }

    private data class Remote(
        val isLoading: Boolean,
        val page: YouTubeRepository.ArtistPage? = null,
        val songs: List<Song> = emptyList(),
        val error: Exception? = null,
    )

    /** What is saved shows at once; the artist's YouTube page is added when it is there. */
    private fun pageOf(id: Long, saved: Flow<Pair<Artist?, List<Song>>>): Flow<Remote> = flow {
        emit(Remote(isLoading = true))
        val name = saved.first().first?.name
        if (name != null && name.lowercase() in NOT_A_NAME) {
            emit(Remote(isLoading = false))
            return@flow
        }
        val page = try {
            youTubeRepository.artistPage(id, name)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("ArtistDebug", "The artist's page could not be loaded: ${e.message}")
            emit(Remote(isLoading = false, error = e))
            return@flow
        }
        emit(Remote(isLoading = false, page = page, songs = page?.topSongs.orEmpty()))
        if (page == null) return@flow
        try {
            emit(Remote(isLoading = false, page = page, songs = youTubeRepository.allSongs(page)))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("ArtistDebug", "Only the top songs could be loaded: ${e.message}")
        }
    }

    /** Where a card of the page leads; null for a playlist, which has no page of its own. */
    suspend fun routeOf(collection: YouTubeCollection): String? {
        val id = youTubeRepository.pageIdFor(collection) ?: return null
        return if (collection.kind == YouTubeCollection.Kind.ARTIST) Screen.ArtistDetail.createRoute(id)
        else Screen.AlbumDetail.createRoute(id)
    }

    /**
     * Called from the UI when the user selects a custom image from the system photo picker.
     * Copies the image to internal storage, persists the path to DB, and triggers palette regeneration.
     */
    fun setCustomImage(sourceUri: Uri) {
        val artistId = _uiState.value.artist?.id ?: return
        viewModelScope.launch {
            try {
                val internalPath = artistImageRepository.setCustomArtistImage(context, artistId, sourceUri)
                if (!internalPath.isNullOrBlank()) {
                    val oldEffectiveUrl = _uiState.value.effectiveImageUrl

                    // Regenerate palette from the new image url — invalidate old and warm-up new
                    if (!oldEffectiveUrl.isNullOrBlank() && oldEffectiveUrl != internalPath) {
                        themeStateHolder.forceRegenerateColorScheme(oldEffectiveUrl)
                    }
                    val newScheme = try {
                        themeStateHolder.forceRegenerateColorScheme(internalPath)
                        themeStateHolder.getOrGenerateColorScheme(internalPath)
                    } catch (e: Exception) {
                        Log.w("ArtistDebug", "Failed to regenerate color scheme for custom image: ${e.message}")
                        null
                    }

                    _artistColorScheme.value = newScheme
                    _uiState.update { state ->
                        // Cache-busting: add timestamp to internalPath to force Coil to reload
                        val effectiveUrlWithBust = "$internalPath?t=${System.currentTimeMillis()}"
                        state.copy(
                            effectiveImageUrl = effectiveUrlWithBust,
                            artist = state.artist?.copy(customImageUri = internalPath)
                        )
                    }
                }
            } catch (e: Exception) {
                Log.e("ArtistDebug", "Failed to set custom image: ${e.message}")
            }
        }
    }

    /**
     * Called when the user wants to revert to the Deezer-sourced image.
     */
    fun clearCustomImage() {
        val artist = _uiState.value.artist ?: return
        viewModelScope.launch {
            try {
                val oldEffectiveUrl = _uiState.value.effectiveImageUrl
                artistImageRepository.clearCustomArtistImage(context, artist.id)

                // Fall back to Deezer URL
                val deezerUrl = artistImageRepository.getArtistImageUrl(artist.name, artist.id)
                val newEffectiveUrl = deezerUrl.takeIf { !it.isNullOrBlank() }

                // Invalidate old custom image palette
                if (!oldEffectiveUrl.isNullOrBlank()) {
                    themeStateHolder.forceRegenerateColorScheme(oldEffectiveUrl)
                }

                val newScheme = if (!newEffectiveUrl.isNullOrBlank()) {
                    try {
                        themeStateHolder.getOrGenerateColorScheme(newEffectiveUrl)
                    } catch (e: Exception) {
                        Log.w("ArtistDebug", "Failed to regenerate palette after clear: ${e.message}")
                        null
                    }
                } else null

                _artistColorScheme.value = newScheme
                _uiState.update { state ->
                    state.copy(
                        effectiveImageUrl = newEffectiveUrl,
                        artist = state.artist?.copy(customImageUri = null, imageUrl = deezerUrl)
                    )
                }

            } catch (e: Exception) {
                Log.e("ArtistDebug", "Failed to clear custom image: ${e.message}")
            }
        }
    }

    fun removeSongFromAlbumSection(songId: String) {
        _uiState.update { currentState ->
            val updatedAlbumSections = currentState.albumSections.map { section ->
                val updatedSongs = section.songs.filterNot { it.id == songId }
                section.copy(songs = updatedSongs)
            }.filter { it.songs.isNotEmpty() }

            currentState.copy(
                albumSections = updatedAlbumSections,
                songs = currentState.songs.filterNot { it.id == songId }
            )
        }
    }
}

private val songDisplayComparator = compareBy<Song> { it.discNumber ?: 1 }
    .thenBy { if (it.trackNumber > 0) it.trackNumber else Int.MAX_VALUE }
    .thenBy { it.title.lowercase() }

private val NOT_A_NAME = setOf("", "<unknown>", "unknown", "unknown artist", "youtube music", "various artists")

private fun buildAlbumSections(songs: List<Song>, withoutAlbum: String): List<ArtistAlbumSection> {
    if (songs.isEmpty()) return emptyList()

    val sections = songs
        .groupBy { it.albumId to it.album }
        .map { (key, albumSongs) ->
            val sortedSongs = albumSongs.sortedWith(songDisplayComparator)
            val albumYear = albumSongs.mapNotNull { song -> song.year.takeIf { it > 0 } }.maxOrNull()
            val albumArtUri = albumSongs.firstNotNullOfOrNull { it.albumArtUriString }
            ArtistAlbumSection(
                albumId = key.first,
                title = if (key.first == YouTubeRepository.UNKNOWN_ALBUM_ID || key.second.isBlank()) withoutAlbum else key.second,
                year = albumYear,
                albumArtUriString = albumArtUri,
                songs = sortedSongs
            )
        }

    val (withYear, withoutYear) = sections.partition { it.year != null }
    val withYearSorted = withYear.sortedWith(
        compareByDescending<ArtistAlbumSection> { it.year ?: Int.MIN_VALUE }
            .thenBy { it.title.lowercase() }
    )
    val withoutYearSorted = withoutYear.sortedBy { it.title.lowercase() }

    return withYearSorted + withoutYearSorted
}
