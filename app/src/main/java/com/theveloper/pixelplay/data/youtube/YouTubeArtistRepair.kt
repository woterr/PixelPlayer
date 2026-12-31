package com.theveloper.pixelplay.data.youtube

import com.theveloper.pixelplay.data.database.ArtistEntity
import com.theveloper.pixelplay.data.database.MusicDao
import com.theveloper.pixelplay.data.database.SongArtistCrossRef
import com.theveloper.pixelplay.data.database.serializeArtistRefs
import com.theveloper.pixelplay.data.model.Song
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import timber.log.Timber

/** Versions before 0.8 stored a dot, a play count or a length as the artist of some songs. */
@Singleton
class YouTubeArtistRepair @Inject constructor(
    private val catalog: YouTubeCatalogStore,
    private val innerTube: InnerTubeClient,
    private val youTube: YouTubeRepository,
    private val musicDao: MusicDao,
) {
    suspend fun run() {
        val wrong = catalog.playedSongs().filterNot { it.artist.isLikelyArtist() }.take(PER_START)
        for (old in wrong) {
            val song = try {
                old.youtubeVideoId?.let { innerTube.fetchTrack(it) }?.takeIf { it.artist.isLikelyArtist() && it.artist != "Unknown artist" }
                    ?.let(youTube::toSong)
            } catch (e: IOException) {
                Timber.w(e, "Could not look up the artists of old songs")
                return
            } ?: continue
            catalog.correct(old.id, song)
            correctInLibrary(song)
        }
    }

    private suspend fun correctInLibrary(song: Song) {
        val saved = musicDao.getSongsByIdsListSimple(listOf(song.id.toLong())).firstOrNull() ?: return
        musicDao.insertArtists(song.artists.map { ArtistEntity(id = it.id, name = it.name, trackCount = 0) })
        musicDao.insertSongs(
            listOf(
                saved.copy(
                    artistName = song.artist, artistId = song.artistId, albumArtist = song.albumArtist,
                    contentUriString = song.contentUriString,
                    artistsJson = song.artists.takeIf { it.size > 1 }?.let(::serializeArtistRefs),
                )
            )
        )
        musicDao.deleteCrossRefsForSong(saved.id)
        musicDao.insertSongArtistCrossRefs(song.artists.map { SongArtistCrossRef(saved.id, it.id, it.isPrimary) })
    }

    private companion object {
        const val PER_START = 30
    }
}
