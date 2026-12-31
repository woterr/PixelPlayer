package com.theveloper.pixelplay.data.youtube

import com.theveloper.pixelplay.data.database.StreamedSongEntity
import com.theveloper.pixelplay.data.database.YouTubeCatalogDao
import com.theveloper.pixelplay.data.database.YouTubeEntityRow
import com.theveloper.pixelplay.data.model.Song
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import timber.log.Timber

/**
 * Remembers what the app has seen of YouTube Music: which page an artist or album id stands
 * for, and the details of songs that were shown or played without being in the library.
 */
@Singleton
class YouTubeCatalogStore @Inject constructor(
    private val dao: YouTubeCatalogDao,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val entities = ConcurrentHashMap<Long, YouTubeEntityRow>()
    private val plays = AtomicInteger()

    /** Songs handed to the UI in this session; any of them can be liked or put in a playlist. */
    private val shown = object : LinkedHashMap<String, Song>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Song>): Boolean = size > MAX_SHOWN
    }

    /** Only entries with a page are worth storing; the rest are found again by name. */
    fun remember(song: Song, pages: List<YouTubeEntityRow>) {
        synchronized(shown) { shown[song.id] = song }
        val fresh = pages.filter { it.browseId != null && entities.put(it.id, it) != it }
        if (fresh.isNotEmpty()) {
            scope.launch {
                runCatching { dao.upsertEntities(fresh) }
                    .onFailure { Timber.w(it, "Could not store YouTube page ids") }
            }
        }
    }

    suspend fun rememberPage(page: YouTubeEntityRow) {
        entities[page.id] = page
        dao.upsertEntities(listOf(page))
    }

    suspend fun page(id: Long): YouTubeEntityRow? = entities[id] ?: dao.entity(id)

    /** Name of an artist whose page id was never seen, taken from a song that was played. */
    suspend fun artistName(id: Long): String? = dao.artistName(id)

    suspend fun recordPlayed(song: Song, playedAt: Long = System.currentTimeMillis()) {
        val id = song.id.toLongOrNull() ?: return
        dao.upsertSong(
            StreamedSongEntity(
                id = id,
                title = song.title,
                artist = song.artist,
                artistId = song.artistId,
                album = song.album,
                albumId = song.albumId,
                contentUri = song.contentUriString,
                artworkUrl = song.albumArtUriString,
                durationMs = song.duration,
                lastPlayed = playedAt,
            )
        )
        if (plays.incrementAndGet() % TRIM_EVERY == 0) dao.trimSongs(MAX_STREAMED)
    }

    fun songsByIds(ids: List<Long>): Flow<List<Song>> =
        dao.songsByIds(ids).map { rows -> rows.map { it.toSong() } }

    suspend fun playedSongs(): List<Song> = dao.allSongs().map { it.toSong() }

    /** Replaces the details of a played song and keeps when it was played. */
    suspend fun correct(id: String, song: Song) {
        val key = id.toLongOrNull() ?: return
        val playedAt = dao.songsByIds(listOf(key)).first().firstOrNull()?.lastPlayed ?: return
        synchronized(shown) { shown[id] = song }
        recordPlayed(song.copy(id = id), playedAt)
    }

    fun shownSong(id: String): Song? = synchronized(shown) { shown[id] }

    companion object {
        private const val MAX_SHOWN = 3_000
        private const val MAX_STREAMED = 5_000
        private const val TRIM_EVERY = 50

        internal fun StreamedSongEntity.toSong(): Song = Song(
            id = id.toString(),
            title = title,
            artist = artist,
            artistId = artistId,
            artists = YouTubeRepository.artistRefs(
                YtSongUri.track(contentUri)?.artists.orEmpty(),
                fallbackName = artist,
            ),
            album = album,
            albumId = albumId,
            albumArtist = artist,
            path = "",
            contentUriString = contentUri,
            albumArtUriString = artworkUrl,
            duration = durationMs,
            mimeType = null,
            bitrate = null,
            sampleRate = null,
            youtubeVideoId = YtSongUri.videoId(contentUri),
        )
    }
}
