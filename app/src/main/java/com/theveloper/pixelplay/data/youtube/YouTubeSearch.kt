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

/** What an artist's page shows. Texts such as "206M monthly audience" come ready to show, in the phone's language. */
data class YouTubeArtistPage(
    val name: String,
    val about: String?,
    val audience: String?,
    val subscribers: String?,
    val artworkUrl: String?,
    val topTracks: List<YouTubeTrack>,
    /** The playlist with all of the songs, of which [topTracks] are the first. */
    val allSongsId: String?,
    val shelves: List<Shelf>,
) {
    /** A titled row of albums, playlists or artists, or of videos. */
    data class Shelf(val title: String, val collections: List<YouTubeCollection>, val videos: List<YouTubeTrack>)
}
