package com.theveloper.pixelplay.data.youtube

import com.theveloper.pixelplay.data.database.YouTubeEntityRow
import com.theveloper.pixelplay.data.model.Album
import com.theveloper.pixelplay.data.model.Artist
import com.theveloper.pixelplay.data.model.ArtistRef
import com.theveloper.pixelplay.data.model.Song
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.absoluteValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * Bridges the YouTube Music data layer to PixelPlayer's domain model.
 *
 * YouTube tracks are mapped to [Song] on demand and only enter the Room library
 * when they are liked or put in a playlist ([YouTubeLibraryMirror]). The video id travels inside the
 * `ytmusic://<videoId>` content URI, which keeps every existing PixelPlayer
 * surface (queue, history, media session, lyrics sheet) working unchanged.
 */
@Singleton
class YouTubeRepository @Inject constructor(
    private val innerTube: InnerTubeClient,
    private val extractor: YouTubeStreamExtractor,
    private val auth: YtMusicAuthManager,
    private val catalog: YouTubeCatalogStore,
    private val preferences: YtMusicPreferences,
) {
    val connection: Flow<YtConnection> = preferences.connection
    val homeMixEnabled: Flow<Boolean> = preferences.homeMixEnabled
    val preferOpus: Flow<Boolean> = preferences.preferOpus

    suspend fun isConnected(): Boolean = auth.currentConnection().isConnected

    suspend fun searchSongs(query: String, limit: Int = 20): List<Song> = withContext(Dispatchers.IO) {
        // Anonymous WEB_REMIX search works without an account, so the
        // catalogue stays browsable before the user connects (playback is
        // resolved locally by NewPipe and needs no session either).
        runCatching { innerTube.searchSongs(query, limit).map(::toSong) }.getOrDefault(emptyList())
    }

    /**
     * Personalized feed used as the data source for the home "Your Mix" card.
     *
     * Only a connected account has real recommendations, so an anonymous or
     * failed fetch returns nothing and the local listening mix stays visible
     * instead of being replaced by editorial charts.
     */
    suspend fun homeMix(limit: Int = 30): List<Song> = withContext(Dispatchers.IO) {
        if (!auth.currentConnection().isConnected) return@withContext emptyList()
        runCatching { innerTube.fetchHomeSongs(limit) }
            .getOrDefault(emptyList())
            .map(::toSong)
            .distinctBy { it.id }
    }

    fun cachedStream(videoId: String): YouTubeAudioStream? = extractor.cached(videoId)

    suspend fun resolveStream(videoId: String): YouTubeAudioStream = withContext(Dispatchers.IO) {
        extractor.resolveAudioStream(
            videoId = videoId,
            preferOpus = runCatching { preferOpus.first() }.getOrDefault(false),
        )
    }

    /** Looks up where a song is before it is needed. */
    suspend fun prepareStream(videoId: String) =
        extractor.prepare(videoId, runCatching { preferOpus.first() }.getOrDefault(false))

    fun warmUpStreams() = extractor.preWarm()

    suspend fun resolveStream(song: Song): YouTubeAudioStream? {
        val videoId = song.youTubeId ?: return null
        return resolveStream(videoId)
    }

    /**
     * Stream used by the download manager: resolves fresh (the playback cache
     * is dropped — a URL cached here could be minutes old and steal the
     * transfer budget) with Opus preferred, the WebM rendition
     * [WebmOpusRemuxer] unwraps into tagged Ogg Opus.
     */
    suspend fun resolveDownloadStream(videoId: String): YouTubeAudioStream =
        withContext(Dispatchers.IO) {
            extractor.invalidateCache(videoId)
            extractor.resolveAudioStream(
                videoId = videoId,
                preferOpus = true,
            )
        }


    fun invalidateStream(videoId: String) {
        extractor.invalidatePlayerState(videoId)
    }

    /** Throws when YouTube Music cannot be reached. */
    suspend fun search(query: String, category: YouTubeSearchCategory): YouTubeSearchResult =
        innerTube.search(query, category).let { page ->
            YouTubeSearchResult(page.tracks.map(::toSong).distinctBy { it.id }, page.collections)
        }

    suspend fun searchSuggestions(input: String): List<String> = innerTube.searchSuggestions(input)

    /**
     * Songs of a search result. Album pages list neither artist nor cover per song, only a
     * play count where the artist would be, so those come from the album itself.
     */
    suspend fun collectionSongs(collection: YouTubeCollection): List<Song> {
        val isAlbum = collection.kind == YouTubeCollection.Kind.ALBUM
        return innerTube.fetchCollectionSongs(collection.browseId).map { track ->
            toSong(
                track.copy(
                    artist = collection.artistName?.takeIf { isAlbum } ?: track.artist,
                    album = track.album ?: collection.title.takeIf { isAlbum },
                    albumBrowseId = track.albumBrowseId ?: collection.browseId.takeIf { isAlbum },
                    artworkUrl = track.artworkUrl ?: collection.artworkUrl,
                )
            )
        }.distinctBy { it.id }
    }

    data class ArtistPage(
        val artist: Artist,
        val about: String?,
        val audience: String?,
        val subscribers: String?,
        val topSongs: List<Song>,
        val shelves: List<ArtistShelf>,
        internal val allSongsId: String?,
    )

    /** Either albums, playlists and artists, or videos. */
    data class ArtistShelf(val title: String, val collections: List<YouTubeCollection>, val videos: List<Song>)

    data class AlbumPage(val album: Album, val songs: List<Song>)

    /**
     * The page of an artist, found by the page id when it is known and else by the name, so
     * it also works for artists in the library. Null when YouTube has no such artist; throws when
     * it cannot be reached. [knownName] is the name in the library, if any.
     */
    suspend fun artistPage(id: Long, knownName: String?): ArtistPage? {
        val known = catalog.page(id)
        val name = known?.name ?: knownName ?: catalog.artistName(id) ?: return null
        val browseId = known?.browseId ?: artistIdNamed(name, name)
            ?: firstArtistOf(name)?.let { artistIdNamed(name, it) } ?: return null
        val page = innerTube.fetchArtist(browseId) ?: return null
        return ArtistPage(
            artist = Artist(id = id, name = name, songCount = 0, imageUrl = page.artworkUrl),
            about = page.about,
            audience = page.audience,
            subscribers = page.subscribers,
            topSongs = page.topTracks.map(::toSong),
            shelves = page.shelves.map { shelf -> ArtistShelf(shelf.title, shelf.collections, shelf.videos.map(::toSong)) },
            allSongsId = page.allSongsId,
        )
    }

    private suspend fun artistIdNamed(name: String, query: String): String? =
        artistNamed(name, innerTube.search(query, YouTubeSearchCategory.ARTISTS).collections) { it.title }?.browseId

    /** Everything the artist's page lists as a song, most played first. */
    suspend fun allSongs(page: ArtistPage): List<Song> =
        page.allSongsId?.let { innerTube.fetchPlaylistSongs(it, maxTracks = 1_000) }.orEmpty()
            .map(::toSong).distinctBy { it.id }.ifEmpty { page.topSongs }

    /** The app's id of an album or artist, by which its page can then be opened. Null for a playlist. */
    suspend fun pageIdFor(collection: YouTubeCollection): Long? {
        val id = when (collection.kind) {
            YouTubeCollection.Kind.ARTIST -> artistIdFor(collection.title)
            YouTubeCollection.Kind.ALBUM -> albumIdFor(collection.browseId)
            YouTubeCollection.Kind.PLAYLIST -> return null
        }
        catalog.rememberPage(
            YouTubeEntityRow(id, collection.title, collection.browseId, collection.artistName, collection.artworkUrl)
        )
        return id
    }

    /**
     * The album of a song that came without one, as videos and many search results do. When
     * there is none to be found the song stands alone, like a single.
     */
    suspend fun albumOf(song: Song): AlbumPage {
        try {
            val listed = innerTube.search("${song.title} ${song.displayArtist}", YouTubeSearchCategory.SONGS).tracks
                .filter { it.albumBrowseId != null && SongLinkResolver.sameArtist(it.artist, song.displayArtist) }
            val match = SongLinkResolver.bestMatch(song.title, song.displayArtist, song.duration, listed)
            if (match != null) albumPage(toSong(match).albumId, match.album, match.artist)?.let { return it }
        } catch (e: java.io.IOException) {
            timber.log.Timber.w(e, "Could not look for the album of a song")
        }
        return AlbumPage(
            Album(
                id = UNKNOWN_ALBUM_ID,
                title = song.title,
                artist = song.displayArtist,
                year = song.year,
                dateAdded = song.dateAdded,
                albumArtUriString = song.albumArtUriString,
                songCount = 1,
            ),
            listOf(song),
        )
    }

    /** Same contract as [artistPage]. */
    suspend fun albumPage(id: Long, knownTitle: String?, knownArtist: String?): AlbumPage? {
        val page = catalog.page(id)
        val title = page?.name ?: knownTitle ?: return null
        val artist = page?.artistName ?: knownArtist
        val collection = page?.browseId?.let {
            YouTubeCollection(it, title, "", artist, page.artworkUrl, YouTubeCollection.Kind.ALBUM)
        } ?: innerTube.search("$title ${artist.orEmpty()}", YouTubeSearchCategory.ALBUMS).collections
            .firstOrNull { found ->
                found.title.equals(title, ignoreCase = true) &&
                    (artist == null || found.artistName.equals(artist, ignoreCase = true))
            } ?: return null
        val songs = collectionSongs(collection).mapIndexed { index, song -> song.copy(trackNumber = index + 1) }
        if (songs.isEmpty()) return null
        return AlbumPage(
            album = Album(
                id = id,
                title = title,
                artist = artist ?: songs.first().artist,
                year = 0,
                dateAdded = 0L,
                albumArtUriString = collection.artworkUrl ?: songs.firstNotNullOfOrNull { it.albumArtUriString },
                songCount = songs.size,
            ),
            songs = songs,
        )
    }

    /** A page opened by its address, with the id the rest of the app knows it by. */
    data class OpenedPage(val id: Long, val collection: YouTubeCollection)

    suspend fun openPage(browseId: String): OpenedPage? {
        val page = innerTube.fetchPage(browseId) ?: return null
        val id = when (page.kind) {
            YouTubeCollection.Kind.ARTIST -> artistIdFor(page.title)
            YouTubeCollection.Kind.ALBUM -> albumIdFor(browseId)
            YouTubeCollection.Kind.PLAYLIST -> 0L
        }
        if (id != 0L) {
            catalog.rememberPage(YouTubeEntityRow(id, page.title, browseId, page.artistName, page.artworkUrl))
        }
        return OpenedPage(id, page)
    }

    /** A song shown in this session, by its app id. */
    fun shownSong(id: String): Song? = catalog.shownSong(id)

    suspend fun pageIdOf(id: Long): String? = catalog.page(id)?.browseId

    suspend fun browseIdOf(handle: String): String? = innerTube.resolveHandle(handle)

    /** A song opened by its video id. Null when YouTube does not know it. */
    suspend fun song(videoId: String): Song? {
        catalog.shownSong(songIdFor(videoId).toString())?.let { return it }
        return innerTube.fetchTrack(videoId)?.let(::toSong)
    }

    /** Rebuilds the song of a queued `ytmusic://` item, e.g. after a restart. */
    fun songFromUri(contentUri: String, artworkUrl: String?, durationMs: Long = 0L): Song? =
        YtSongUri.track(contentUri, artworkUrl)?.let(::toSong)
            ?.let { if (it.duration <= 0L && durationMs > 0L) it.copy(duration = durationMs) else it }

    suspend fun recordPlayed(contentUri: String, artworkUrl: String?, durationMs: Long) {
        songFromUri(contentUri, artworkUrl, durationMs)?.let { catalog.recordPlayed(it) }
    }

    /** Adds the song to the account's history when that is switched on. */
    suspend fun reportPlayed(contentUri: String) {
        if (!preferences.syncHistory.first() || !isConnected()) return
        val videoId = YtSongUri.track(contentUri, null)?.videoId ?: return
        try {
            innerTube.reportPlayed(videoId)
        } catch (e: java.io.IOException) {
            timber.log.Timber.w(e, "Could not add a song to the YouTube history")
        }
    }

    fun toSong(track: YouTubeTrack): Song {
        val artistName = track.artist.ifBlank { "YouTube Music" }
        val albumName = track.album?.takeIf { it.isNotBlank() } ?: UNKNOWN_ALBUM
        val artistId = artistIdFor(artistName)
        // Many albums share a title ("Greatest Hits"), so the page id decides when it is known.
        val albumId = albumIdFor(track.albumBrowseId ?: albumName.lowercase())
        val contentUriString = YtSongUri.encode(
            videoId = track.videoId,
            title = track.title,
            artist = artistName,
            album = albumName,
            durationSeconds = track.durationSeconds,
            artists = track.artists,
            albumBrowseId = track.albumBrowseId,
        )
        val song = Song(
            id = songIdFor(track.videoId).toString(),
            title = track.title,
            artist = artistName,
            artistId = artistId,
            artists = artistRefs(track.artists, artistName),
            album = albumName,
            albumId = albumId,
            albumArtist = artistName,
            path = "",
            contentUriString = contentUriString,
            albumArtUriString = track.artworkUrl,
            duration = (track.durationSeconds ?: 0).coerceAtLeast(0) * 1_000L,
            genre = null,
            lyrics = null,
            isFavorite = false,
            trackNumber = 0,
            discNumber = null,
            year = 0,
            dateAdded = 0L,
            dateModified = 0L,
            mimeType = null,
            bitrate = null,
            sampleRate = null,
            youtubeVideoId = track.videoId,
        )
        catalog.remember(
            song,
            pages = track.artists.map { YouTubeEntityRow(artistIdFor(it.name), it.name, it.browseId) } +
                listOfNotNull(
                    track.albumBrowseId?.let {
                        YouTubeEntityRow(albumId, albumName, it, artistName = artistName, artworkUrl = track.artworkUrl)
                    }
                ),
        )
        return song
    }

    companion object {
        /** Distinct id band so YouTube ids never collide with local or cloud ids. */
        private const val YOUTUBE_SONG_ID_OFFSET = 15_000_000_000_000L
        private const val YOUTUBE_ALBUM_ID_OFFSET = 16_000_000_000_000L
        private const val YOUTUBE_ARTIST_ID_OFFSET = 17_000_000_000_000L

        private const val UNKNOWN_ALBUM = "YouTube Music"

        /** Shared by all songs whose album YouTube does not name. It is not an album to open or list. */
        val UNKNOWN_ALBUM_ID: Long = albumIdFor(UNKNOWN_ALBUM.lowercase())

        fun songIdFor(videoId: String): Long =
            -(YOUTUBE_SONG_ID_OFFSET + stableHash(videoId))

        fun artistIdFor(name: String): Long = -(YOUTUBE_ARTIST_ID_OFFSET + stableHash(name.lowercase()))

        private fun albumIdFor(key: String): Long = -(YOUTUBE_ALBUM_ID_OFFSET + stableHash(key))

        /** A hash is below 2^31, so every kind of id has a band of its own. */
        fun isYouTubeSongId(id: Long): Boolean = -id - YOUTUBE_SONG_ID_OFFSET in 0..Int.MAX_VALUE + 1L
        fun isYouTubeAlbumId(id: Long): Boolean = -id - YOUTUBE_ALBUM_ID_OFFSET in 0..Int.MAX_VALUE + 1L
        fun isYouTubeArtistId(id: Long): Boolean = -id - YOUTUBE_ARTIST_ID_OFFSET in 0..Int.MAX_VALUE + 1L

        /** The first credit is the primary artist. */
        fun artistRefs(credits: List<YouTubeArtistCredit>, fallbackName: String): List<ArtistRef> =
            credits.ifEmpty { listOf(YouTubeArtistCredit(fallbackName, null)) }
                .distinctBy { it.name.lowercase() }
                .mapIndexed { index, credit ->
                    ArtistRef(id = artistIdFor(credit.name), name = credit.name, isPrimary = index == 0)
                }

        private fun stableHash(value: String): Long =
            value.hashCode().toLong().absoluteValue
    }
}
