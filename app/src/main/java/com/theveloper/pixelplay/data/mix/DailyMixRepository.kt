package com.theveloper.pixelplay.data.mix

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.playback.AutoplayRadio
import com.theveloper.pixelplay.data.repository.MusicRepository
import com.theveloper.pixelplay.data.stats.PlaybackStatsRepository
import com.theveloper.pixelplay.data.youtube.InnerTubeClient
import com.theveloper.pixelplay.data.youtube.YouTubeRepository
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import timber.log.Timber

/** What a mix was made from, which its description has to be honest about. */
enum class MixKind { PERSONAL, LIBRARY, ACCOUNT, POPULAR, REQUESTED }

data class TodaysMix(val day: Long, val kind: MixKind, val picks: List<MixPick>) {
    val songs: List<Song> get() = picks.map { it.song }

    /** The played artists it leans on most, by what is really in it. */
    val mainArtists: List<String>
        get() = picks.filter { it.reason == MixReason.FAMILIAR || it.reason == MixReason.REDISCOVERED }
            .filterNot { it.song.artist.none(Char::isLetterOrDigit) || it.song.artist.startsWith("<unknown") }
            .groupBy { DailyMixBuilder.artistKeyOf(it.song) }.values
            .sortedByDescending { it.size }.take(3).map { it.first().song.artist.substringBefore(',').trim() }
}

@Serializable
internal data class SavedMix(
    val day: Long,
    val salt: Int = 0,
    val kind: MixKind = MixKind.PERSONAL,
    val songs: List<SavedPick> = emptyList(),
    /** Ids of the mix before, which today's should not repeat. */
    val previous: List<String> = emptyList(),
    /** Removed songs, and until when they stay out. */
    val hidden: Map<String, Long> = emptyMap(),
    /** When new songs were last looked for. */
    val lookedAt: Long = 0,
)

/** [uri], [artwork] and [duration] are kept for streamed songs: one not played yet is stored nowhere else. */
@Serializable
internal data class SavedPick(
    val id: String,
    val reason: MixReason,
    val lastPlayed: Long? = null,
    val becauseOf: String? = null,
    val uri: String? = null,
    val artwork: String? = null,
    val duration: Long = 0,
)

/** One mix for each day, kept until the next one. */
@Singleton
class DailyMixRepository @Inject constructor(
    private val dataStore: DataStore<Preferences>,
    private val music: MusicRepository,
    private val stats: PlaybackStatsRepository,
    private val radio: AutoplayRadio,
    private val youTube: YouTubeRepository,
    private val innerTube: InnerTubeClient,
    private val skipLog: SkipLog,
) {
    private val mutex = Mutex()

    suspend fun current(): TodaysMix? = read()?.let { restore(it) }?.takeIf { it.picks.isNotEmpty() }

    /**
     * The mix of today, made now when there is none yet. [another] asks for a different one.
     * [onDraft] gets a version without new songs while those are looked up, when nothing else can be shown.
     */
    suspend fun today(another: Boolean = false, libraryChanged: Boolean = false, onDraft: (TodaysMix) -> Unit = {}): TodaysMix? = mutex.withLock {
        withContext(Dispatchers.Default) {
            val now = System.currentTimeMillis()
            val day = DailyMixBuilder.dayOf(now)
            val saved = read()
            val isToday = saved?.day == day
            val hidden = saved?.hidden.orEmpty().filterValues { it > now }
            val before = saved?.songs.orEmpty().map { it.id }
            val previous = if (isToday && !another) saved?.previous.orEmpty() else before
            val salt = if (isToday) (saved?.salt ?: 0) + (if (another) 1 else 0) else 0
            val keeps = saved != null && isToday && !another
            val isStopgap = saved != null && isStopgap(saved, libraryChanged)
            if (keeps && !isStopgap && !lacksNew(saved!!, now)) return@withContext shown(saved)

            val songs = music.getListenableSongsOnce()
            val remade = !keeps || (isStopgap && songs.isNotEmpty())
            if (!remade && !lacksNew(saved!!, now)) return@withContext shown(saved)
            val builder = DailyMixBuilder(
                songs = songs,
                listens = stats.exportEventsForBackup().map { Listen(it.songId, it.timestamp, it.durationMs) } + skipLog.all(),
                liked = music.getFavoriteSongIdsOnce(),
                previous = previous.toSet(),
                hidden = hidden.keys,
                day = day,
                salt = salt,
                now = now,
            )
            if (!remade) {
                val new = builder.build(similarSongs(builder.seeds(SEEDS)) + accountSongs()).filter { it.reason == MixReason.NEW }
                val more = saved!!.copy(songs = withNew(saved.songs, new.map(::save)), lookedAt = now)
                write(more)
                return@withContext shown(more)
            }

            val localKind = if (builder.isPersonal) MixKind.PERSONAL else MixKind.LIBRARY
            if (before.isEmpty()) {
                builder.build(emptyList()).takeIf { it.isNotEmpty() }?.let { onDraft(TodaysMix(day, localKind, it)) }
            }

            val fromAccount = accountSongs()
            val found = similarSongs(builder.seeds(SEEDS)) + fromAccount
            val discoveries = found.ifEmpty { if (songs.isEmpty()) popularSongs() else emptyList() }
            val kind = when {
                builder.isPersonal || songs.isNotEmpty() -> localKind
                fromAccount.isNotEmpty() -> MixKind.ACCOUNT
                else -> MixKind.POPULAR
            }
            val mix = TodaysMix(day, kind, builder.build(discoveries))
            if (mix.picks.isEmpty()) return@withContext null
            write(SavedMix(day, salt, kind, mix.picks.map(::save), previous, hidden, now))
            mix
        }
    }

    private suspend fun shown(saved: SavedMix): TodaysMix? = restore(saved).takeIf { it.picks.isNotEmpty() }

    /** Made while there was little to choose from, as on the first start, before the library was read. */
    private fun isStopgap(saved: SavedMix, libraryChanged: Boolean): Boolean = libraryChanged && saved.kind != MixKind.REQUESTED &&
        (saved.songs.size < FEW_SONGS || saved.kind == MixKind.POPULAR || saved.kind == MixKind.ACCOUNT)

    /** Made without a connection. The new songs are added later, and the rest stays as it is. */
    private fun lacksNew(saved: SavedMix, now: Long): Boolean = saved.kind != MixKind.REQUESTED &&
        saved.songs.none { it.reason == MixReason.NEW } && now - saved.lookedAt > LOOK_AGAIN_MS

    /** Puts [new] where the songs are that matter least, without moving any other. */
    private fun withNew(songs: List<SavedPick>, new: List<SavedPick>): List<SavedPick> {
        val spare = songs.indices.filter { songs[it].reason == MixReason.LIBRARY }.reversed() +
            songs.indices.filter { songs[it].reason == MixReason.FAMILIAR }.reversed()
        val added = new.take(DailyMixBuilder.SIZE * 3 / 10)
        val places = spare.take((songs.size + added.size - DailyMixBuilder.SIZE).coerceIn(0, added.size)).sorted()
        val result = songs.toMutableList()
        places.forEachIndexed { index, place -> result[place] = added[index] }
        return result + added.drop(places.size)
    }

    /** Takes a song out, and keeps it out of the mixes of the coming weeks. */
    suspend fun remove(songId: String) = mutex.withLock {
        val saved = read() ?: return@withLock
        write(
            saved.copy(
                songs = saved.songs.filterNot { it.id == songId },
                hidden = saved.hidden + (songId to System.currentTimeMillis() + DailyMixBuilder.HIDE_MS),
            ),
        )
    }

    /** Puts a mix that was asked for in place of today's. */
    suspend fun replace(songs: List<Song>): TodaysMix = mutex.withLock {
        val now = System.currentTimeMillis()
        val saved = read()
        val mix = TodaysMix(DailyMixBuilder.dayOf(now), MixKind.REQUESTED, songs.map { MixPick(it, MixReason.LIBRARY) })
        write(
            SavedMix(mix.day, saved?.salt ?: 0, mix.kind, mix.picks.map(::save), saved?.songs.orEmpty().map { it.id }, saved?.hidden.orEmpty(), now),
        )
        mix
    }

    private suspend fun similarSongs(seeds: List<Song>): List<Discovery> = coroutineScope {
        seeds.map { seed ->
            async {
                lookUp {
                    radio.next(seed, emptySet(), RADIO_SIZE).ranked(seed.artist.substringBefore(',').trim())
                }
            }
        }.awaitAll().flatten()
    }

    private suspend fun accountSongs(): List<Discovery> =
        if (youTube.homeMixEnabled.first()) lookUp { youTube.homeMix(DailyMixBuilder.SIZE).ranked(null) } else emptyList()

    private suspend fun popularSongs(): List<Discovery> =
        lookUp { innerTube.fetchCharts(DailyMixBuilder.SIZE * 2).map(youTube::toSong).ranked(null) }

    /** New songs are an extra: without a connection the mix does without them. */
    private suspend fun lookUp(find: suspend () -> List<Discovery>): List<Discovery> = try {
        withTimeoutOrNull(LOOK_UP_MS) { find() }.orEmpty()
    } catch (e: IOException) {
        Timber.w(e, "Could not look for new songs")
        emptyList()
    }

    private fun List<Song>.ranked(becauseOf: String?) = mapIndexed { index, song -> Discovery(song, 1.0 - index.toDouble() / size, becauseOf) }

    private fun save(pick: MixPick): SavedPick {
        val streamed = pick.song.takeIf { it.isYouTube }
        return SavedPick(
            pick.song.id, pick.reason, pick.lastPlayed, pick.becauseOf,
            streamed?.contentUriString, streamed?.albumArtUriString, streamed?.duration ?: 0,
        )
    }

    private suspend fun restore(saved: SavedMix): TodaysMix {
        val stored = music.getSongsByIds(saved.songs.map { it.id }).first().associateBy { it.id }
        return TodaysMix(
            saved.day, saved.kind,
            saved.songs.mapNotNull { pick ->
                val song = stored[pick.id] ?: pick.uri?.let { youTube.songFromUri(it, pick.artwork, pick.duration) }
                song?.let { MixPick(it, pick.reason, pick.lastPlayed, pick.becauseOf) }
            },
        )
    }

    private suspend fun read(): SavedMix? = dataStore.data.first()[KEY]?.let { text ->
        try {
            json.decodeFromString<SavedMix>(text)
        } catch (e: SerializationException) {
            Timber.w(e, "Saved mix is unreadable")
            null
        }
    }

    private suspend fun write(mix: SavedMix) {
        dataStore.edit { it[KEY] = json.encodeToString(SavedMix.serializer(), mix) }
    }

    private companion object {
        val KEY = stringPreferencesKey("todays_mix")
        val json = Json { ignoreUnknownKeys = true }
        const val SEEDS = 3
        const val RADIO_SIZE = 25
        const val FEW_SONGS = 10
        const val LOOK_UP_MS = 8_000L
        const val LOOK_AGAIN_MS = 30 * 60 * 1000L
    }
}
