package com.theveloper.pixelplay.presentation.screens.search.components

import androidx.compose.runtime.Immutable
import com.theveloper.pixelplay.data.model.SearchFilterType
import com.theveloper.pixelplay.data.model.SearchResultItem
import com.theveloper.pixelplay.data.youtube.YouTubeCollection

/** One heading of the results and what is listed below it. */
@Immutable
data class SearchSection(
    val type: SearchFilterType,
    val fromYouTube: Boolean,
    val items: List<SearchResultItem>,
    /** There are more; the [type] filter lists them all. */
    val hasMore: Boolean,
)

private const val PREVIEW_SONGS = 6
private const val PREVIEW_OTHERS = 3

private val sectionTypes = listOf(
    SearchFilterType.SONGS, SearchFilterType.ALBUMS, SearchFilterType.ARTISTS, SearchFilterType.PLAYLISTS,
)

/**
 * The library first, then YouTube Music. With every category on one page each is cut to a
 * preview, so that a hundred songs do not bury the artist that was searched for.
 */
fun searchSections(results: List<SearchResultItem>, filter: SearchFilterType): List<SearchSection> {
    val groups = results.groupBy { it.isFromYouTube to it.type }
    return listOf(false, true).flatMap { fromYouTube ->
        sectionTypes.mapNotNull { type ->
            val items = groups[fromYouTube to type] ?: return@mapNotNull null
            val limit = when {
                filter != SearchFilterType.ALL -> items.size
                type == SearchFilterType.SONGS -> PREVIEW_SONGS
                else -> PREVIEW_OTHERS
            }
            SearchSection(type, fromYouTube, items.take(limit), hasMore = items.size > limit)
        }
    }
}

private val SearchResultItem.isFromYouTube: Boolean
    get() = this is SearchResultItem.YouTubeItem || (this is SearchResultItem.SongItem && fromYouTube)

private val SearchResultItem.type: SearchFilterType
    get() = when (this) {
        is SearchResultItem.SongItem -> SearchFilterType.SONGS
        is SearchResultItem.AlbumItem -> SearchFilterType.ALBUMS
        is SearchResultItem.ArtistItem -> SearchFilterType.ARTISTS
        is SearchResultItem.PlaylistItem -> SearchFilterType.PLAYLISTS
        is SearchResultItem.YouTubeItem -> when (collection.kind) {
            YouTubeCollection.Kind.ALBUM -> SearchFilterType.ALBUMS
            YouTubeCollection.Kind.ARTIST -> SearchFilterType.ARTISTS
            YouTubeCollection.Kind.PLAYLIST -> SearchFilterType.PLAYLISTS
        }
    }
