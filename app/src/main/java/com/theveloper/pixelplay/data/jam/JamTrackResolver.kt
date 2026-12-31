package com.theveloper.pixelplay.data.jam

import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.repository.MusicRepository
import com.theveloper.pixelplay.data.youtube.InnerTubeClient
import com.theveloper.pixelplay.data.youtube.YouTubeTrack
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlinx.coroutines.flow.first

/**
 * Jam never moves audio between devices. A room carries a [JamTrackRef] and
 * every device resolves it against its own sources: the same YouTube video when
 * one exists, otherwise a local copy, otherwise a YouTube search match.
 */
@Singleton
class JamTrackResolver @Inject constructor(
    private val musicRepository: MusicRepository,
    private val innerTubeClient: InnerTubeClient,
) {
    fun toRef(song: Song): JamTrackRef {
        val youtubeId = song.youTubeId
        return JamTrackRef(
            provider = if (youtubeId != null) "youtube" else "local",
            providerId = song.id,
            youtubeId = youtubeId,
            title = song.title,
            artist = song.displayArtist,
            album = song.album,
            durationMs = song.duration,
            artworkUrl = song.albumArtUriString,
        ).normalized()
    }

    suspend fun resolve(ref: JamTrackRef): Song? {
        val normalized = ref.normalized()
        normalized.youtubeId?.takeIf { it.isNotBlank() }?.let { videoId ->
            return youtubeSong(videoId, normalized)
        }

        val query = listOf(normalized.title, normalized.artist)
            .filter { it.isNotBlank() }
            .joinToString(" ")
        if (query.isBlank()) return null

        val local = runCatching {
            musicRepository.searchSongs(query).first()
        }.getOrDefault(emptyList())
        local.firstOrNull { durationMatches(it.duration, normalized.durationMs) }?.let { return it }
        local.firstOrNull { it.title.equals(normalized.title, ignoreCase = true) }?.let { return it }

        val youtube = runCatching {
            innerTubeClient.searchSongs(query, limit = 10)
        }.getOrDefault(emptyList())
        return youtube
            .mapNotNull { track -> score(track, normalized).takeIf { it > 0 }?.let { score -> track to score } }
            .maxByOrNull { it.second }
            ?.first
            ?.let { youtubeSong(it.videoId, normalized, it) }
    }

    fun youtubeSong(videoId: String): Song = youtubeSong(
        videoId = videoId,
        ref = JamTrackRef(
            provider = "youtube",
            youtubeId = videoId,
            title = "YouTube",
            artist = "YouTube Music",
        ),
    )

    fun youtubeSong(videoId: String, ref: JamTrackRef, track: YouTubeTrack? = null): Song {
        val title = track?.title?.takeIf { it.isNotBlank() }
            ?: ref.title.takeIf { it.isNotBlank() }
            ?: "YouTube"
        val artist = track?.artist?.takeIf { it.isNotBlank() }
            ?: ref.artist.takeIf { it.isNotBlank() }
            ?: "YouTube Music"
        val durationMs = track?.durationSeconds?.times(1000L)
            ?: ref.durationMs.takeIf { it > 0L }
            ?: 0L
        val artwork = track?.artworkUrl ?: ref.artworkUrl
        return Song(
            id = "yt:$videoId",
            title = title,
            artist = artist,
            artistId = stableNegativeId(videoId),
            album = track?.album.orEmpty().ifBlank { ref.album },
            albumId = -1L,
            path = "",
            contentUriString = "ytmusic://$videoId",
            albumArtUriString = artwork,
            duration = durationMs,
            mimeType = "audio/webm",
            bitrate = null,
            sampleRate = null,
            youtubeVideoId = videoId,
        )
    }

    private fun score(track: YouTubeTrack, ref: JamTrackRef): Int {
        if (track.videoId.isBlank()) return 0
        var score = 0
        val candidateTitle = normalize(track.title)
        val requestedTitle = normalize(ref.title)
        when {
            candidateTitle == requestedTitle -> score += 4
            candidateTitle.contains(requestedTitle) || requestedTitle.contains(candidateTitle) -> score += 2
        }
        val candidateArtist = normalize(track.artist)
        val requestedArtist = normalize(ref.artist)
        if (requestedArtist.isNotBlank() && candidateArtist.isNotBlank()) {
            if (candidateArtist.contains(requestedArtist) || requestedArtist.contains(candidateArtist)) score += 2
        }
        val trackMs = track.durationSeconds?.times(1000L)
        if (ref.durationMs > 0L && trackMs != null) {
            score += when (abs(trackMs - ref.durationMs)) {
                in 0..3_000L -> 3
                in 3_001..10_000L -> 1
                else -> -1
            }
        }
        return score
    }

    private fun durationMatches(candidateMs: Long, expectedMs: Long): Boolean {
        if (expectedMs <= 0L || candidateMs <= 0L) return false
        return abs(candidateMs - expectedMs) <= 4_000L
    }

    private fun stableNegativeId(value: String): Long {
        val hash = value.hashCode().toLong()
        return -(abs(hash) + 10_000_000L)
    }

    private fun normalize(value: String): String =
        value.lowercase()
            .replace(Regex("[\\[\\](){}]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
}
