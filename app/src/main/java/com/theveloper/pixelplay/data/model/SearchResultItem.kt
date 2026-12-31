package com.theveloper.pixelplay.data.model

import androidx.compose.runtime.Immutable
import com.theveloper.pixelplay.data.youtube.YouTubeCollection

@Immutable
sealed interface SearchResultItem {
    /** [fromYouTube] marks an online result; a YouTube song saved in the library is not one. */
    data class SongItem(val song: Song, val fromYouTube: Boolean = false) : SearchResultItem
    data class AlbumItem(val album: Album) : SearchResultItem
    data class ArtistItem(val artist: Artist) : SearchResultItem
    data class PlaylistItem(val playlist: Playlist) : SearchResultItem
    data class YouTubeItem(val collection: YouTubeCollection) : SearchResultItem
}
