package com.theveloper.pixelplay.data.youtube

import com.theveloper.pixelplay.data.database.AlbumEntity
import com.theveloper.pixelplay.data.database.ArtistEntity
import com.theveloper.pixelplay.data.database.MusicDao
import com.theveloper.pixelplay.data.database.SongArtistCrossRef
import com.theveloper.pixelplay.data.database.SongEntity
import com.theveloper.pixelplay.data.database.SourceType
import com.theveloper.pixelplay.data.database.serializeArtistRefs
import com.theveloper.pixelplay.data.model.Song
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first
import timber.log.Timber

/**
 * Mirrors YouTube songs into the unified library so they keep resolving
 * after the session that produced them (saved AI playlists reference song
 * ids, and only Room-resolvable ids survive app restarts).
 *
 * This is the same pattern the Jellyfin/Navidrome integrations use:
 * supplementary rows with negative per-source ids, tagged
 * [SourceType.YOUTUBE], rebuilt from the metadata carried inside the
 * `ytmusic://` URI. Nothing is written for fully-local songs.
 */
@Singleton
class YouTubeLibraryMirror @Inject constructor(
    private val musicDao: MusicDao,
    private val catalog: YouTubeCatalogStore,
) {

    /** Saves those of [songIds] that are YouTube songs the library does not hold yet. */
    suspend fun saveToLibrary(songIds: Collection<String>) {
        val wanted = songIds.filter { id -> id.toLongOrNull()?.let(YouTubeRepository::isYouTubeSongId) == true }.distinct()
        wanted.chunked(LOOKUP_CHUNK).forEach { chunk ->
            val saved = musicDao.getSongsByIds(chunk.map { it.toLong() }, emptyList(), false).first()
                .mapTo(HashSet()) { it.id.toString() }
            val missing = chunk.filterNot { it in saved }
            if (missing.isEmpty()) return@forEach
            val played = catalog.songsByIds(missing.map { it.toLong() }).first().associateBy { it.id }
            mirrorForPersistence(missing.mapNotNull { catalog.shownSong(it) ?: played[it] })
        }
    }

    /** Like [mirrorForPersistence], but leaves the rows of songs that are already saved alone. */
    suspend fun saveMissing(songs: List<Song>) {
        songs.filter { it.id.toLongOrNull() != null }.chunked(LOOKUP_CHUNK).forEach { chunk ->
            val saved = musicDao.getSongsByIds(chunk.map { it.id.toLong() }, emptyList(), false).first()
                .mapTo(HashSet()) { it.id.toString() }
            mirrorForPersistence(chunk.filterNot { it.id in saved })
        }
    }

    /**
     * Upserts the YouTube songs in [songs] (song + artist + album rows).
     * Local songs are left untouched; artist/album stubs collapse into
     * their song's primary ids so library pages never dangle.
     */
    suspend fun mirrorForPersistence(songs: List<Song>) {
        val youtubeSongs = songs.filter { it.youTubeId != null && it.id.toLongOrNull() != null }
        if (youtubeSongs.isEmpty()) return

        val now = System.currentTimeMillis()
        val entities = mutableListOf<SongEntity>()
        val artists = LinkedHashMap<Long, ArtistEntity>()
        val albums = LinkedHashMap<Long, AlbumEntity>()
        val crossRefs = mutableListOf<SongArtistCrossRef>()

        youtubeSongs.forEach { song ->
            val songId = song.id.toLongOrNull() ?: return@forEach
            val primaryArtistName = song.artist.ifBlank { YOUTUBE_FALLBACK_ARTIST }
            val primaryArtistId = song.artistId

            song.artists
                .filter { it.id != 0L }
                .forEachIndexed { index, artistRef ->
                    artists.putIfAbsent(
                        artistRef.id,
                        ArtistEntity(id = artistRef.id, name = artistRef.name, trackCount = 0)
                    )
                    crossRefs.add(SongArtistCrossRef(songId, artistRef.id, index == 0))
                }

            val albumId = song.albumId.takeIf { it != 0L }
                ?: YouTubeRepository.songIdFor(song.youTubeId.orEmpty())
            albums.putIfAbsent(
                albumId,
                AlbumEntity(
                    id = albumId,
                    title = song.album.ifBlank { YOUTUBE_FALLBACK_ALBUM },
                    artistName = primaryArtistName,
                    artistId = primaryArtistId.takeIf { it != 0L } ?: albumId,
                    albumArtUriString = song.albumArtUriString,
                    songCount = 0,
                    dateAdded = now,
                    year = song.year,
                    albumArtist = song.albumArtist
                )
            )

            entities.add(
                SongEntity(
                    id = songId,
                    title = song.title,
                    artistName = song.artist,
                    artistId = primaryArtistId,
                    albumArtist = song.albumArtist,
                    albumName = song.album.ifBlank { YOUTUBE_FALLBACK_ALBUM },
                    albumId = albumId,
                    contentUriString = song.contentUriString,
                    albumArtUriString = song.albumArtUriString,
                    duration = song.duration,
                    genre = song.genre,
                    isFavorite = song.isFavorite,
                    lyrics = song.lyrics,
                    trackNumber = song.trackNumber,
                    discNumber = song.discNumber,
                    filePath = "",
                    parentDirectoryPath = "",
                    dateAdded = now,
                    year = song.year,
                    mimeType = null,
                    bitrate = null,
                    sampleRate = null,
                    artistsJson = song.artists.takeIf { it.size > 1 }?.let(::serializeArtistRefs),
                    sourceType = SourceType.fromContentUri(song.contentUriString)
                )
            )
        }

        if (entities.isEmpty()) return

        runCatching {
            musicDao.insertArtists(artists.values.toList())
            musicDao.insertAlbums(
                albums.values.map { album ->
                    album.copy(songCount = entities.count { it.albumId == album.id })
                }
            )
            musicDao.insertSongs(entities)
            musicDao.insertSongArtistCrossRefs(crossRefs)
        }.onFailure { Timber.w(it, "Failed to mirror YouTube songs into the library") }
    }

    private companion object {
        const val LOOKUP_CHUNK = 500
        const val YOUTUBE_FALLBACK_ARTIST = "YouTube Music"
        const val YOUTUBE_FALLBACK_ALBUM = "YouTube Music"
    }
}
