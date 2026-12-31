package com.theveloper.pixelplay.data.links

import com.theveloper.pixelplay.data.model.Album
import com.theveloper.pixelplay.data.model.Artist
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.preferences.PlaylistPreferencesRepository
import com.theveloper.pixelplay.data.repository.MusicRepository
import com.theveloper.pixelplay.data.youtube.YouTubeCollection
import com.theveloper.pixelplay.data.youtube.YouTubeRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first

/** Where a link leads. [songs] is filled when the link asks to start playing. */
sealed interface LinkTarget {
    val songs: List<Song>

    data class Play(override val songs: List<Song>) : LinkTarget
    data class ArtistPage(val id: Long, override val songs: List<Song>) : LinkTarget
    data class AlbumPage(val id: Long, override val songs: List<Song>) : LinkTarget
    data class PlaylistPage(val id: String, override val songs: List<Song>) : LinkTarget
    data class YouTubePlaylist(val collection: YouTubeCollection, override val songs: List<Song>) : LinkTarget
}

/** What the share sheet offers for one thing. */
data class ShareLink(
    val title: String,
    val subtitle: String,
    val artworkUrl: String?,
    val appLink: String,
    /** The same link, but it starts playing. Null when [appLink] already does. */
    val playLink: String? = null,
    val webUrl: String? = null,
    /** Points into this phone's library, so it opens nothing on another phone. */
    val thisPhoneOnly: Boolean = false,
)

@Singleton
class AppLinkOpener @Inject constructor(
    private val youTube: YouTubeRepository,
    private val music: MusicRepository,
    private val playlists: PlaylistPreferencesRepository,
) {
    /** Null when the thing does not exist (any more). Throws when YouTube cannot be reached. */
    suspend fun open(link: AppLink): LinkTarget? = when (link) {
        is AppLink.Jam, is AppLink.Search, is AppLink.Theme -> null
        is AppLink.Track -> youTube.song(link.videoId)?.let { LinkTarget.Play(listOf(it)) }
        is AppLink.Handle -> youTube.browseIdOf(link.handle)?.let { openPage(it, play = false) }
        is AppLink.Page -> openPage(link.browseId, link.play)
        is AppLink.Song -> music.getSong(link.id).first()?.let { LinkTarget.Play(listOf(it)) }
        is AppLink.Playlist -> playlists.getPlaylistsOnce().find { it.id == link.id }?.let { playlist ->
            LinkTarget.PlaylistPage(playlist.id, playlistSongs(playlist.songIds, link.play))
        }
        is AppLink.Album -> music.getAlbumById(link.id).first()?.let {
            LinkTarget.AlbumPage(it.id, if (link.play) music.getSongsForAlbum(it.id).first() else emptyList())
        }
        is AppLink.Artist -> music.getArtistById(link.id).first()?.let {
            LinkTarget.ArtistPage(it.id, if (link.play) music.getSongsForArtist(it.id).first() else emptyList())
        }
    }

    private suspend fun openPage(browseId: String, play: Boolean): LinkTarget? {
        val page = youTube.openPage(browseId) ?: return null
        val songs = if (play) youTube.collectionSongs(page.collection) else emptyList()
        return when (page.collection.kind) {
            YouTubeCollection.Kind.ARTIST -> LinkTarget.ArtistPage(page.id, songs)
            YouTubeCollection.Kind.ALBUM -> LinkTarget.AlbumPage(page.id, songs)
            YouTubeCollection.Kind.PLAYLIST -> LinkTarget.YouTubePlaylist(page.collection, songs)
        }
    }

    /** The stored order matters and the query does not keep it. */
    private suspend fun playlistSongs(ids: List<String>, play: Boolean): List<Song> {
        if (!play) return emptyList()
        val byId = music.getSongsByIds(ids).first().associateBy { it.id }
        return ids.mapNotNull(byId::get)
    }

    suspend fun linkFor(artist: Artist): ShareLink {
        val browseId = youTube.pageIdOf(artist.id)
        return ShareLink(
            title = artist.name,
            subtitle = "",
            artworkUrl = artist.effectiveImageUrl,
            appLink = browseId?.let { AppLinks.page(it) } ?: AppLinks.artist(artist.id),
            playLink = browseId?.let { AppLinks.page(it, play = true) } ?: AppLinks.artist(artist.id, play = true),
            webUrl = browseId?.let(AppLinks::webPage),
            thisPhoneOnly = browseId == null,
        )
    }

    suspend fun linkFor(album: Album): ShareLink {
        val browseId = youTube.pageIdOf(album.id)
        return ShareLink(
            title = album.title,
            subtitle = album.artist,
            artworkUrl = album.albumArtUriString,
            appLink = browseId?.let { AppLinks.page(it) } ?: AppLinks.album(album.id),
            playLink = browseId?.let { AppLinks.page(it, play = true) } ?: AppLinks.album(album.id, play = true),
            webUrl = browseId?.let(AppLinks::webPage),
            thisPhoneOnly = browseId == null,
        )
    }

    companion object {
        fun linkFor(collection: YouTubeCollection) = ShareLink(
            title = collection.title,
            subtitle = collection.subtitle,
            artworkUrl = collection.artworkUrl,
            appLink = AppLinks.page(collection.browseId),
            playLink = AppLinks.page(collection.browseId, play = true),
            webUrl = AppLinks.webPage(collection.browseId),
        )

        fun linkForPlaylist(id: String, name: String, artworkUrl: String?) = ShareLink(
            title = name,
            subtitle = "",
            artworkUrl = artworkUrl,
            appLink = AppLinks.playlist(id),
            playLink = AppLinks.playlist(id, play = true),
            thisPhoneOnly = true,
        )
    }
}
