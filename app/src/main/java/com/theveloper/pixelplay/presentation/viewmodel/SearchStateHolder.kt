package com.theveloper.pixelplay.presentation.viewmodel

import com.theveloper.pixelplay.data.model.SearchFilterType
import com.theveloper.pixelplay.data.model.SearchHistoryItem
import com.theveloper.pixelplay.data.model.SearchResultItem
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.repository.MusicRepository
import com.theveloper.pixelplay.data.youtube.YouTubeCollection
import com.theveloper.pixelplay.data.youtube.YouTubeRepository
import com.theveloper.pixelplay.data.youtube.YouTubeSearchCategory
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.FlowPreview

/**
 * Manages search state and operations.
 * Extracted from PlayerViewModel to improve modularity.
 *
 * Responsibilities:
 * - Search query execution
 * - Search filter management
 * - Search history CRUD operations
 */
@Singleton
class SearchStateHolder @Inject constructor(
    private val musicRepository: MusicRepository,
    private val youTubeRepository: YouTubeRepository,
) {
    private companion object {
        const val SEARCH_DEBOUNCE_MS = 300L
    }

    private data class SearchRequest(
        val query: String,
        val requestId: Long,
    )

    // Search State
    private val _searchResults = MutableStateFlow<ImmutableList<SearchResultItem>>(persistentListOf())
    val searchResults = _searchResults.asStateFlow()

    /**
     * True from the moment a query is typed until both the local and YouTube
     * searches for the latest request have settled. The UI uses this to show a
     * spinner instead of flashing "no results" during the debounce window.
     */
    private val _isSearching = MutableStateFlow(false)
    val isSearching = _isSearching.asStateFlow()

    /** True when the latest search could only cover the library. */
    private val _isYouTubeUnreachable = MutableStateFlow(false)
    val isYouTubeUnreachable = _isYouTubeUnreachable.asStateFlow()

    /** Completions of the current query from YouTube Music. */
    private val _suggestions = MutableStateFlow<ImmutableList<String>>(persistentListOf())
    val suggestions = _suggestions.asStateFlow()

    private val _selectedSearchFilter = MutableStateFlow(SearchFilterType.ALL)
    val selectedSearchFilter = _selectedSearchFilter.asStateFlow()

    private val _searchHistory = MutableStateFlow<ImmutableList<SearchHistoryItem>>(persistentListOf())
    val searchHistory = _searchHistory.asStateFlow()

    private val searchRequests = MutableSharedFlow<SearchRequest>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    private val latestSearchRequestId = AtomicLong(0L)

    private var scope: CoroutineScope? = null
    private var searchJob: Job? = null

    /**
     * Initialize with ViewModel scope.
     */
    fun initialize(scope: CoroutineScope) {
        this.scope = scope
        observeSearchRequests()
    }

    @OptIn(FlowPreview::class)
    private fun observeSearchRequests() {
        searchJob?.cancel()
        searchJob = scope?.launch {
            searchRequests
                .debounce(SEARCH_DEBOUNCE_MS)
                .collectLatest { request ->
                    val normalizedQuery = request.query

                    if (normalizedQuery.isBlank()) {
                        if (_searchResults.value.isNotEmpty()) {
                            _searchResults.value = persistentListOf()
                        }
                        if (request.requestId == latestSearchRequestId.get()) {
                            _isSearching.value = false
                        }
                        return@collectLatest
                    }

                    try {
                        val currentFilter = _selectedSearchFilter.value
                        coroutineScope {
                            var library: List<SearchResultItem>? = null
                            var youTube: List<SearchResultItem>? = null

                            fun publishResults() {
                                if (request.requestId != latestSearchRequestId.get()) return
                                // Never YouTube alone: the library would then be inserted above
                                // what is on screen, out of sight.
                                if (library == null) return
                                // A YouTube song saved to the library has the same id; list it once.
                                val libraryIds = library.orEmpty()
                                    .mapNotNullTo(HashSet()) { (it as? SearchResultItem.SongItem)?.song?.id }
                                val results = library.orEmpty() + youTube.orEmpty().filterNot {
                                    it is SearchResultItem.SongItem && it.song.id in libraryIds
                                }
                                _searchResults.value = results.toImmutableList()
                                // The library keeps being observed after its first answer, so
                                // "done" is when both have answered, not when both have ended.
                                if (library != null && youTube != null) _isSearching.value = false
                            }

                            // In parallel, so the network never delays the library.
                            launch {
                                youTube = loadYouTubeResults(request, currentFilter)
                                publishResults()
                            }
                            launch {
                                musicRepository.searchAll(normalizedQuery, currentFilter)
                                    .catch { e ->
                                        Timber.e(e, "Library search failed")
                                        emit(emptyList())
                                    }
                                    .collect {
                                        library = it
                                        publishResults()
                                    }
                            }
                            launch {
                                val suggestions = youTubeRepository.searchSuggestions(normalizedQuery)
                                if (request.requestId == latestSearchRequestId.get()) {
                                    _suggestions.value = suggestions.toImmutableList()
                                }
                            }
                        }
                    } catch (cancellation: CancellationException) {
                        // Superseded by a newer query.
                        throw cancellation
                    } catch (e: Exception) {
                        if (request.requestId == latestSearchRequestId.get()) {
                            Timber.e(e, "Error performing search")
                            _isSearching.value = false
                        }
                    }
                }
        }
    }

    fun updateSearchFilter(filterType: SearchFilterType) {
        if (_selectedSearchFilter.value == filterType) return
        _selectedSearchFilter.value = filterType
        // The old category's results must not pose as the new one's while it loads.
        _searchResults.value = persistentListOf()
        _isSearching.value = true
    }

    private suspend fun loadYouTubeResults(request: SearchRequest, filter: SearchFilterType): List<SearchResultItem> {
        val category = when (filter) {
            SearchFilterType.ALL -> YouTubeSearchCategory.ALL
            SearchFilterType.SONGS -> YouTubeSearchCategory.SONGS
            SearchFilterType.ALBUMS -> YouTubeSearchCategory.ALBUMS
            SearchFilterType.ARTISTS -> YouTubeSearchCategory.ARTISTS
            SearchFilterType.PLAYLISTS -> YouTubeSearchCategory.PLAYLISTS
        }
        return try {
            val found = youTubeRepository.search(request.query, category)
            found.songs.map { SearchResultItem.SongItem(it, fromYouTube = true) } +
                found.collections.map { SearchResultItem.YouTubeItem(it) }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (e: Exception) {
            Timber.w(e, "YouTube Music search failed")
            if (request.requestId == latestSearchRequestId.get()) _isYouTubeUnreachable.value = true
            emptyList()
        }
    }

    suspend fun artistPageIdOf(collection: YouTubeCollection): Long? = youTubeRepository.pageIdFor(collection)

    suspend fun songsOf(collection: YouTubeCollection): List<Song> = try {
        youTubeRepository.collectionSongs(collection)
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (e: Exception) {
        Timber.w(e, "Could not load %s", collection.browseId)
        emptyList()
    }

    fun loadSearchHistory(limit: Int = 15) {
        scope?.launch {
            try {
                val history = withContext(Dispatchers.IO) {
                    musicRepository.getRecentSearchHistory(limit)
                }
                _searchHistory.value = history.toImmutableList()
            } catch (e: Exception) {
                Timber.e(e, "Error loading search history")
            }
        }
    }

    fun onSearchQuerySubmitted(query: String) {
        scope?.launch {
            if (query.isNotBlank()) {
                try {
                    withContext(Dispatchers.IO) {
                        musicRepository.addSearchHistoryItem(query)
                    }
                    loadSearchHistory()
                } catch (e: Exception) {
                    Timber.e(e, "Error adding search history item")
                }
            }
        }
    }

    fun performSearch(query: String) {
        val normalizedQuery = query.trim()

        val requestId = latestSearchRequestId.incrementAndGet()
        _isYouTubeUnreachable.value = false

        if (normalizedQuery.isBlank()) {
            _suggestions.value = persistentListOf()
            if (_searchResults.value.isNotEmpty()) {
                _searchResults.value = persistentListOf()
            }
            _isSearching.value = false
        } else {
            // Set immediately (before the debounce) so the UI shows a loading
            // state instead of flashing the empty-results message.
            _isSearching.value = true
        }

        searchRequests.tryEmit(SearchRequest(normalizedQuery, requestId))
    }

    fun deleteSearchHistoryItem(query: String) {
        scope?.launch {
            try {
                withContext(Dispatchers.IO) {
                    musicRepository.deleteSearchHistoryItemByQuery(query)
                }
                loadSearchHistory()
            } catch (e: Exception) {
                Timber.e(e, "Error deleting search history item")
            }
        }
    }

    fun clearSearchHistory() {
        scope?.launch {
            try {
                withContext(Dispatchers.IO) {
                    musicRepository.clearSearchHistory()
                }
                _searchHistory.value = persistentListOf()
            } catch (e: Exception) {
                Timber.e(e, "Error clearing search history")
            }
        }
    }

    fun onCleared() {
        searchJob?.cancel()
        scope = null
    }
}
