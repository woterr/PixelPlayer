package com.theveloper.pixelplay.data.mix

import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.youtube.YouTubeRepository
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Random
import kotlin.math.ln
import kotlin.math.pow

/** Why a song is in the mix. */
enum class MixReason { FAMILIAR, REDISCOVERED, NEW, LIBRARY }

/** [lastPlayed] is set for a rediscovered song, [becauseOf] is the artist that led to a new one. */
data class MixPick(val song: Song, val reason: MixReason, val lastPlayed: Long? = null, val becauseOf: String? = null)

data class Listen(val songId: String, val at: Long, val listenedMs: Long)

/** An unheard song. [rank] is 1 at the top of the list it came from and goes towards 0. */
data class Discovery(val song: Song, val rank: Double, val becauseOf: String?)

/**
 * Picks and orders the songs of a day: mostly familiar ones, some not heard for a while and
 * some new ones. The same input gives the same mix, so it holds still for the day.
 */
class DailyMixBuilder(
    songs: List<Song>,
    listens: List<Listen>,
    liked: Set<String>,
    private val previous: Set<String>,
    hidden: Set<String>,
    private val day: Long,
    private val salt: Int,
    private val now: Long,
) {
    private class Track(val key: String, val artistKey: String, val song: Song, val ids: Set<String>, val liked: Boolean) {
        var weight = 0.0
        var plays = 0
        var lastPlayed: Long? = null
        var skips = 0.0
        var skipsInARow = 0
        var lastSkip = 0L
        val isSkippedAway: Boolean get() = skipsInARow >= SKIPS_TO_HIDE
    }

    private val tracks: List<Track> = songs.groupBy(::keyOf).map { (key, copies) ->
        // The file plays without a connection, so it stands for both.
        Track(key, artistKeyOf(copies.first()), copies.firstOrNull { !it.isYouTube } ?: copies.first(),
            copies.mapTo(HashSet()) { it.id }, copies.any { it.id in liked || it.isFavorite })
    }
    private val knownKeys = tracks.mapTo(HashSet()) { it.key }
    private val hiddenIds = hidden
    private val usable: List<Track>
    private val artistAffinity: Map<String, Double>
    private val maxFrequency: Double

    init {
        val byId = HashMap<String, Track>()
        tracks.forEach { track -> track.ids.forEach { byId[it] = track } }
        listens.sortedBy { it.at }.forEach { listen -> byId[listen.songId]?.add(listen) }
        usable = tracks.filterNot { track ->
            track.ids.any(hiddenIds::contains) || (track.isSkippedAway && now - track.lastSkip < HIDE_MS)
        }
        val byArtist = tracks.groupBy { it.artistKey }.mapValues { (_, own) -> ln(1 + own.sumOf { it.weight }) }
        val top = byArtist.values.maxOrNull()?.takeIf { it > 0 } ?: 1.0
        artistAffinity = byArtist.mapValues { it.value / top }
        maxFrequency = tracks.maxOfOrNull { ln(1 + it.weight) }?.takeIf { it > 0 } ?: 1.0
    }

    private fun Track.add(listen: Listen) {
        val length = song.duration.takeIf { it > 0 } ?: UNKNOWN_LENGTH_MS
        val share = listen.listenedMs.toDouble() / length
        val ageDays = ((now - listen.at).coerceAtLeast(0) / DAY_MS.toDouble())
        val heard = when {
            share >= 0.5 || listen.listenedMs >= 240_000 -> 1.0
            listen.listenedMs >= 30_000 -> 0.5
            else -> 0.0
        }
        if (heard > 0) {
            weight += heard * (ageDays + 1).pow(-DECAY)
            plays++
            lastPlayed = listen.at
            if (heard == 1.0) skipsInARow = 0
        } else if (share < 0.25) {
            skips = (skips + 0.5.pow(ageDays / SKIP_HALF_LIFE_DAYS)).coerceAtMost(1.0)
            skipsInARow++
            lastSkip = listen.at
        }
    }

    /** Whether there is enough history to speak of the listener's taste. */
    val isPersonal: Boolean get() = tracks.count { it.plays > 0 } >= PERSONAL_FROM

    /** Songs to ask YouTube for similar ones, each by another artist and changing by the day. */
    fun seeds(count: Int): List<Song> = usable.filter { it.plays > 0 }
        .groupBy { it.artistKey }
        .mapNotNull { (_, own) -> own.maxByOrNull { it.weight } }
        .sortedByDescending { artistAffinity[it.artistKey] ?: 0.0 }
        .take(count * 3)
        .sortedByDescending { 0.5 * (artistAffinity[it.artistKey] ?: 0.0) + 0.5 * jitter(it.key) }
        .take(count)
        .map { it.song }

    fun build(discoveries: List<Discovery>, size: Int = SIZE): List<MixPick> {
        val rediscoverable = usable.filter { track ->
            val last = track.lastPlayed
            (track.plays >= 3 || track.liked) && track.skipsInARow == 0 && (last == null && track.liked || last != null && now - last >= REDISCOVER_MS)
        }.toHashSet()
        val maxPlays = usable.maxOfOrNull { it.plays }?.coerceAtLeast(1) ?: 1

        val familiar = usable.filter { it.weight > 0 && it !in rediscoverable }.ranked { track ->
            val score = 0.45 * ln(1 + track.weight) / maxFrequency + 0.25 * affinity(track) +
                (if (track.liked) 0.15 else 0.0) + 0.15 * jitter(track.key) - 0.35 * track.skips
            val rested = if (now - (track.lastPlayed ?: 0) < DAY_MS) 0.3 else 1.0
            score * rested * (if (track.ids.any(previous::contains)) 0.5 else 1.0)
        }.map { MixPick(it.song, MixReason.FAMILIAR) }

        val rediscovered = rediscoverable.toList().ranked { track ->
            (0.5 * track.plays / maxPlays + 0.3 * affinity(track) + 0.2 * jitter(track.key)) * again(track.ids)
        }.map { MixPick(it.song, MixReason.REDISCOVERED, lastPlayed = it.lastPlayed) }

        val rest = usable.filter { it.weight <= 0 && it !in rediscoverable && it.skips == 0.0 }.ranked { track ->
            val isRecent = now - track.song.dateAdded.let { if (it < 100_000_000_000L) it * 1_000 else it } < REDISCOVER_MS
            (0.5 * affinity(track) + (if (isRecent) 0.2 else 0.0) + 0.3 * jitter(track.key)) * again(track.ids)
        }.map { MixPick(it.song, MixReason.LIBRARY) }

        val new = discoveries
            .filter { keyOf(it.song) !in knownKeys && it.song.id !in hiddenIds && (it.song.duration <= 0 || it.song.duration in SONG_LENGTH_MS) }
            .groupBy { keyOf(it.song) }
            .map { (key, found) ->
                val best = found.maxBy { it.rank }
                val score = 0.5 * best.rank + (if (found.size > 1) 0.2 else 0.0) +
                    0.2 * (artistAffinity[artistKeyOf(best.song)] ?: 0.0) + 0.1 * jitter(key)
                MixPick(best.song, MixReason.NEW, becauseOf = best.becauseOf) to score * again(setOf(best.song.id))
            }.sortedByDescending { it.second }.map { it.first }

        val chosen = Chosen(size)
        chosen.take(familiar, size / 2, artistCap = 3)
        chosen.take(rediscovered, size / 5, artistCap = 3)
        chosen.take(new, size - size / 2 - size / 5, artistCap = 3, ownArtistCap = 2)
        for (cap in listOf(3, 5, Int.MAX_VALUE)) {
            listOf(familiar, rest, rediscovered, new).forEach { chosen.take(it, size, artistCap = cap) }
        }
        return inOrder(chosen.picks)
    }

    private class Chosen(private val size: Int) {
        val picks = ArrayList<MixPick>()
        private val ids = HashSet<String>()
        private val artists = HashMap<String, Int>()
        private val albums = HashMap<Long, Int>()

        fun take(from: List<MixPick>, count: Int, artistCap: Int, ownArtistCap: Int = Int.MAX_VALUE) {
            var taken = 0
            val own = HashMap<String, Int>()
            for (pick in from) {
                if (taken >= count || picks.size >= size) return
                val artist = artistKeyOf(pick.song)
                val album = albumOf(pick.song)
                if (pick.song.id in ids || (artists[artist] ?: 0) >= artistCap || (own[artist] ?: 0) >= ownArtistCap) continue
                if (album != null && artistCap != Int.MAX_VALUE && (albums[album] ?: 0) >= artistCap - 1) continue
                picks += pick
                ids += pick.song.id
                artists.merge(artist, 1, Int::plus)
                own.merge(artist, 1, Int::plus)
                album?.let { albums.merge(it, 1, Int::plus) }
                taken++
            }
        }
    }

    private fun affinity(track: Track) = artistAffinity[track.artistKey] ?: 0.0

    private fun again(ids: Set<String>) = if (ids.any(previous::contains)) 0.5 else 1.0

    private fun jitter(key: String): Double = Random(day * 7_919 + salt * 104_729L + key.hashCode()).apply { nextInt() }.nextDouble()

    private fun List<Track>.ranked(score: (Track) -> Double) = map { it to score(it) }.sortedByDescending { it.second }.map { it.first }

    companion object {
        const val SIZE = 30
        private const val DECAY = 0.86
        private const val PERSONAL_FROM = 5
        private const val SKIPS_TO_HIDE = 3
        private const val SKIP_HALF_LIFE_DAYS = 14.0
        private const val UNKNOWN_LENGTH_MS = 180_000L
        private const val DAY_MS = 86_400_000L
        const val HIDE_MS = 30 * DAY_MS
        private const val REDISCOVER_MS = 30 * DAY_MS
        private val SONG_LENGTH_MS = 60_000L..900_000L
        private val PATTERN = listOf(MixReason.FAMILIAR, MixReason.FAMILIAR, MixReason.NEW, MixReason.FAMILIAR, MixReason.REDISCOVERED)

        private val VERSION_NOTE = Regex("""[(\[][^)\]]*\b(feat|ft|with|official|remaster(ed)?|lyrics?|audio|video)\b[^)\]]*[)\]]""", RegexOption.IGNORE_CASE)
        private val NON_WORD = Regex("""[^\p{L}\p{M}\p{N}]+""")

        private fun normalize(text: String) = text.lowercase().replace(NON_WORD, " ").trim()

        internal fun artistKeyOf(song: Song): String =
            normalize((song.artists.firstOrNull { it.isPrimary }?.name ?: song.artist).substringBefore(','))

        internal fun keyOf(song: Song): String =
            artistKeyOf(song) + "|" + normalize(song.title.replace(VERSION_NOTE, " ")).ifEmpty { song.id }

        /** Null when the album is not really known, so that such songs do not count as one album. */
        private fun albumOf(song: Song): Long? =
            song.albumId.takeIf { song.album.isNotBlank() && it != YouTubeRepository.UNKNOWN_ALBUM_ID && !song.album.startsWith("<unknown") }

        /** The day a mix belongs to. Nights count to the day before. */
        fun dayOf(now: Long, zone: ZoneId = ZoneId.systemDefault()): Long =
            Instant.ofEpochMilli(now).atZone(zone).minusHours(4).toLocalDate().toEpochDay()

        fun dateOf(day: Long): LocalDate = LocalDate.ofEpochDay(day)

        /** Follows [PATTERN] and keeps songs of an artist or album apart, as far as the picks allow. */
        internal fun inOrder(picks: List<MixPick>): List<MixPick> {
            val left = picks.toMutableList()
            val order = ArrayList<MixPick>(picks.size)
            while (left.isNotEmpty()) {
                val wanted = PATTERN[order.size % PATTERN.size]
                var next: MixPick? = null
                for (gap in listOf(4, 2, 1, 0)) {
                    val apart = left.filter { pick ->
                        order.takeLast(gap).none { artistKeyOf(it.song) == artistKeyOf(pick.song) } &&
                            (gap < 4 || albumOf(pick.song) == null || order.takeLast(6).none { albumOf(it.song) == albumOf(pick.song) })
                    }
                    // The artist with the most songs left goes first when space gets tight.
                    next = apart.firstOrNull { it.reason == wanted } ?: apart.maxByOrNull { pick -> left.count { artistKeyOf(it.song) == artistKeyOf(pick.song) } }
                    if (next != null) break
                }
                order += next!!
                left.remove(next)
            }
            return order
        }
    }
}
