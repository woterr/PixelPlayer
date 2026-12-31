package com.theveloper.pixelplay.data.youtube

import androidx.compose.runtime.Immutable
import com.theveloper.pixelplay.data.model.Song

/** An album, artist or playlist on YouTube Music. [browseId] opens its page. */
@Immutable
data class YouTubeCollection(
    val browseId: String,
    val title: String,
    val subtitle: String,
    val artistName: String?,
    val artworkUrl: String?,
    val kind: Kind,
) {
    enum class Kind { ALBUM, ARTIST, PLAYLIST }
}

enum class YouTubeSearchCategory { ALL, SONGS, ALBUMS, ARTISTS, PLAYLISTS }

data class YouTubeSearchPage(
    val tracks: List<YouTubeTrack> = emptyList(),
    val collections: List<YouTubeCollection> = emptyList(),
)

data class YouTubeSearchResult(
    val songs: List<Song> = emptyList(),
    val collections: List<YouTubeCollection> = emptyList(),
)
