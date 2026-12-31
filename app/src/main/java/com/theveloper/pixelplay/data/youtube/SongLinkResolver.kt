package com.theveloper.pixelplay.data.youtube

import com.theveloper.pixelplay.data.jam.SongShareLinks
import com.theveloper.pixelplay.data.model.Song
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

/**
 * Finds the YouTube Music link of a song. YouTube songs carry their video id; a local
 * or cloud file is matched by search, and falls back to a search link when nothing
 * matches closely enough. A wrong song is worse than a search page.
 */
@Singleton
class SongLinkResolver @Inject constructor(
    private val innerTube: InnerTubeClient,
) {
    data class Link(val url: String, val isExact: Boolean)

    fun directLink(song: Song): Link? = SongShareLinks.youtubeUrl(song)?.let { Link(it, isExact = true) }

    suspend fun resolve(song: Song): Link {
        directLink(song)?.let { return it }
        return matchVideoId(song)?.let { Link("https://music.youtube.com/watch?v=$it", isExact = true) }
            ?: Link(SongShareLinks.youtubeSearchUrl(song), isExact = false)
    }

    /** The YouTube counterpart of a local or cloud song, or null when nothing matches closely. */
    suspend fun matchVideoId(song: Song): String? =
        match(song.title, song.displayArtist, song.duration)?.videoId

    suspend fun match(title: String, artist: String, durationMs: Long): YouTubeTrack? =
        // searchSongs already swallows network errors into an empty list.
        bestMatch(title, artist, durationMs, innerTube.searchSongs("$title $artist".trim(), limit = 10))

    internal companion object {
        private const val DURATION_TOLERANCE_MS = 4_000L
        private val BRACKETED = Regex("[(\\[{].*?[)\\]}]")
        private val NON_WORD = Regex("[^\\p{L}\\p{M}\\p{N}]+")

        private fun normalize(value: String): String =
            value.lowercase().replace(BRACKETED, " ").replace(NON_WORD, " ").trim()

        private fun overlaps(a: String, b: String): Boolean =
            a.isNotEmpty() && b.isNotEmpty() && (a in b || b in a)

        fun sameArtist(a: String, b: String): Boolean = overlaps(normalize(a), normalize(b))

        /** The title must match, plus either the artist or the length. */
        fun bestMatch(
            title: String,
            artist: String,
            durationMs: Long,
            candidates: List<YouTubeTrack>,
        ): YouTubeTrack? {
            val wantedTitle = normalize(title)
            val wantedArtist = normalize(artist)
            return candidates.mapNotNull { track ->
                val candidateTitle = normalize(track.title)
                if (!overlaps(candidateTitle, wantedTitle)) return@mapNotNull null
                val artistMatches = overlaps(normalize(track.artist), wantedArtist)
                val lengthMatches = track.durationSeconds != null && durationMs > 0 &&
                    abs(track.durationSeconds * 1_000L - durationMs) <= DURATION_TOLERANCE_MS
                if (!artistMatches && !lengthMatches) return@mapNotNull null
                val score = (if (candidateTitle == wantedTitle) 2 else 0) +
                    (if (artistMatches) 2 else 0) + (if (lengthMatches) 1 else 0)
                track to score
            }.maxByOrNull { it.second }?.first
        }
    }
}
