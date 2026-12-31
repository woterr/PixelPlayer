package com.theveloper.pixelplay.data.youtube.sync

import android.content.Context
import androidx.core.util.AtomicFile
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.preferences.PlaylistPreferencesRepository
import com.theveloper.pixelplay.data.repository.MusicRepository
import com.theveloper.pixelplay.data.youtube.InnerTubeClient
import com.theveloper.pixelplay.data.youtube.YouTubeLibraryMirror
import com.theveloper.pixelplay.data.youtube.YouTubeRepository
import com.theveloper.pixelplay.data.youtube.YouTubeTrack
import com.theveloper.pixelplay.data.youtube.YtMusicPreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import timber.log.Timber

/** What both sides held after the last sync, for one account. */
@Serializable
internal data class SyncState(
    @SerialName("account") val account: String = "",
    @SerialName("likes") val likes: Set<String>? = null,
    /** By YouTube playlist id. */
    @SerialName("playlists") val playlists: Map<String, SyncedPlaylist> = emptyMap(),
)

@Serializable
internal data class SyncedPlaylist(
    @SerialName("localId") val localId: String,
    @SerialName("known") val known: Set<String>? = null,
    /** Deleted in the app. The one on YouTube stays, but it does not come back here. */
    @SerialName("detached") val detached: Boolean = false,
)

/**
 * Keeps likes and playlists the same here and in the connected YouTube Music account.
 * A whole playlist is never deleted on YouTube, and songs that are files on this phone stay here.
 */
@Singleton
class YouTubeLibrarySync @Inject constructor(
    @ApplicationContext context: Context,
    private val innerTube: InnerTubeClient,
    private val preferences: YtMusicPreferences,
    private val youTube: YouTubeRepository,
    private val mirror: YouTubeLibraryMirror,
    private val music: MusicRepository,
    private val playlists: PlaylistPreferencesRepository,
) {
    enum class Status { IDLE, RUNNING, DONE, SIGNED_OUT, FAILED }

    private val _status = MutableStateFlow(Status.IDLE)
    val status: StateFlow<Status> = _status.asStateFlow()

    private val file = AtomicFile(File(context.filesDir, "youtube_sync.json"))
    private val json = Json { ignoreUnknownKeys = true }
    private val running = Mutex()

    /** True when nothing is left to retry. */
    suspend fun sync(): Boolean = withContext(Dispatchers.IO) {
        running.withLock {
            if (!preferences.syncLibrary.first() || !youTube.isConnected()) return@withLock true
            _status.value = Status.RUNNING
            try {
                val account = innerTube.fetchAccountInfo()?.let { it.channelHandle ?: it.accountName }
                if (account == null) {
                    _status.value = Status.SIGNED_OUT
                    return@withLock true
                }
                // Another account starts over, so its library is never compared with the old one.
                var state = read().takeIf { it.account == account } ?: SyncState(account)
                state = state.copy(likes = syncLikes(state.likes))
                write(state)
                syncPlaylists(state)
                _status.value = Status.DONE
                true
            } catch (e: CancellationException) {
                _status.value = Status.IDLE
                throw e
            } catch (e: InnerTubeClient.SignedOutException) {
                _status.value = Status.SIGNED_OUT
                true
            } catch (e: IOException) {
                Timber.w(e, "YouTube sync failed")
                _status.value = Status.FAILED
                false
            }
        }
    }

    private suspend fun syncLikes(known: Set<String>?): Set<String> {
        val page = innerTube.fetchOwnPlaylist(LIKED_ID)
        val here = videosIn(music.getFavoriteSongIdsOnce(), music.getFavoriteSongsOnce(), known)
        val plan = SyncPlan.of(known, here, page.videoIds, page.isComplete)

        val songs = page.tracks.filter { it.videoId in plan.addHere }.map(youTube::toSong)
        mirror.saveMissing(songs)
        // YouTube lists the newest first, and the app sorts by when a song was liked.
        songs.asReversed().forEach { music.setFavoriteStatus(it.id, true) }
        plan.removeHere.forEach { music.setFavoriteStatus(YouTubeRepository.songIdFor(it).toString(), false) }

        val liked = plan.addThere.take(MAX_CHANGES).filter { rate(it, liked = true) }
        val unliked = plan.removeThere.take(MAX_CHANGES).filter { rate(it, liked = false) }
        val hereNow = here + songs.mapNotNull { it.youTubeId } - plan.removeHere
        val thereNow = page.videoIds + liked - unliked.toSet()
        return agreed(hereNow, thereNow, plan.removeThere - unliked.toSet())
    }

    private suspend fun rate(videoId: String, liked: Boolean): Boolean {
        delay(PAUSE_MS)
        return accepted { innerTube.rate(videoId, liked) }
    }

    private suspend fun syncPlaylists(start: SyncState) {
        var state = start
        val remote = innerTube.fetchLibraryPlaylists().filterNot { it.playlistId in AUTOMATIC_LISTS }
        val local = playlists.getPlaylistsOnce().associateBy { it.id }

        for (summary in remote) {
            val id = summary.playlistId
            val link = state.playlists[id] ?: SyncedPlaylist(localId = LOCAL_PREFIX + id)
            if (link.detached) continue
            if (link.known != null && link.localId !in local) {
                state = state.with(id, link.copy(detached = true))
                continue
            }
            val page = innerTube.fetchOwnPlaylist(id)
            val here = local[link.localId]
            val songIds = here?.songIds.orEmpty()
            val hereVideos = videosIn(songIds.toSet(), music.getSongsByIds(songIds).first(), link.known)
            val plan = SyncPlan.of(link.known, hereVideos, page.videoIds, page.isComplete)

            val songs = page.tracks.filter { it.videoId in plan.addHere }.map(youTube::toSong)
            mirror.saveMissing(songs)
            if (here == null) {
                playlists.createPlaylist(name = summary.title, songIds = songs.map { it.id }, customId = link.localId)
            } else {
                if (songs.isNotEmpty()) playlists.addSongsToPlaylist(here.id, songs.map { it.id })
                plan.removeHere.forEach {
                    playlists.removeSongFromPlaylist(here.id, YouTubeRepository.songIdFor(it).toString())
                }
            }

            // Someone else's playlist can be followed but not changed.
            val added = if (page.isEditable) addThere(id, plan.addThere.take(MAX_CHANGES)) else emptySet()
            val removed = if (page.isEditable) removeThere(id, plan.removeThere, page.setVideoIds) else emptySet()
            val hereNow = hereVideos + songs.mapNotNull { it.youTubeId } - plan.removeHere
            state = state.with(
                id,
                link.copy(known = agreed(hereNow, page.videoIds + added - removed, plan.removeThere - removed)),
            )
            delay(PAUSE_MS)
        }

        val linked = state.playlists.values.mapTo(HashSet()) { it.localId }
        for (playlist in local.values) {
            if (playlist.id in linked || playlist.source != "LOCAL") continue
            if (playlist.isAiGenerated || playlist.isQueueGenerated) continue
            // Came from YouTube before, e.g. in a backup of another phone.
            if (playlist.id.startsWith(LOCAL_PREFIX)) continue
            val videos = music.getSongsByIds(playlist.songIds).first().associateBy { it.id }
                .let { byId -> playlist.songIds.mapNotNull { byId[it]?.youTubeId } }.distinct()
            if (videos.isEmpty()) continue
            val created = innerTube.createPlaylist(playlist.name, videos.take(MAX_NEW_PLAYLIST)) ?: continue
            state = state.with(created, SyncedPlaylist(playlist.id, videos.take(MAX_NEW_PLAYLIST).toSet()))
            delay(PAUSE_MS)
        }
    }

    private suspend fun addThere(playlistId: String, videoIds: List<String>): Set<String> =
        videoIds.chunked(EDIT_CHUNK).filter { chunk ->
            accepted { innerTube.addToPlaylist(playlistId, chunk) }
        }.flatten().toSet()

    private suspend fun removeThere(playlistId: String, videoIds: Set<String>, setIds: Map<String, String>): Set<String> =
        videoIds.filter { it in setIds }.chunked(EDIT_CHUNK).filter { chunk ->
            accepted { innerTube.removeFromPlaylist(playlistId, chunk.associateWith(setIds::getValue)) }
        }.flatten().toSet()

    /** One refused song, such as a deleted video, must not stop the rest. */
    private suspend fun accepted(change: suspend () -> Unit): Boolean = try {
        change()
        true
    } catch (e: InnerTubeClient.SignedOutException) {
        throw e
    } catch (e: InnerTubeClient.RefusedException) {
        Timber.w(e, "YouTube refused a change")
        false
    }

    private fun SyncState.with(id: String, link: SyncedPlaylist): SyncState =
        copy(playlists = playlists + (id to link)).also(::write)

    private fun read(): SyncState =
        runCatching { json.decodeFromString(SyncState.serializer(), file.readFully().decodeToString()) }
            .getOrDefault(SyncState())

    private fun write(state: SyncState) {
        val stream = file.startWrite()
        try {
            stream.write(json.encodeToString(SyncState.serializer(), state).encodeToByteArray())
            file.finishWrite(stream)
        } catch (e: IOException) {
            file.failWrite(stream)
            throw e
        }
    }

    internal companion object {
        const val LOCAL_PREFIX = "yt_"
        private const val LIKED_ID = "LM"
        /** Liked music, saved episodes. */
        private val AUTOMATIC_LISTS = setOf("LM", "SE")
        private const val PAUSE_MS = 250L
        /** The rest follows with the next sync, so a large library does not look like a flood. */
        private const val MAX_CHANGES = 200
        private const val MAX_NEW_PLAYLIST = 100
        private const val EDIT_CHUNK = 50

        /**
         * Video ids of a list in the app. Known ones are found by their id alone, so a song whose
         * details are missing does not look like it was removed.
         */
        fun videosIn(songIds: Set<String>, songs: List<Song>, known: Set<String>?): Set<String> =
            songs.mapNotNullTo(HashSet()) { it.youTubeId } +
                known.orEmpty().filter { YouTubeRepository.songIdFor(it).toString() in songIds }

        /** Songs on both sides, plus removals still to be repeated on YouTube. */
        fun agreed(here: Set<String>, there: Set<String>, stillToRemove: Set<String>): Set<String> =
            here.intersect(there) + stillToRemove
    }
}

/** A playlist or the likes as the account sees it. */
data class OwnPlaylist(
    val tracks: List<YouTubeTrack>,
    /** Also counts songs that are not available any more, which have no track. */
    val videoIds: Set<String>,
    /** Needed to remove a song. By video id. */
    val setVideoIds: Map<String, String>,
    val isComplete: Boolean,
    val isEditable: Boolean,
)
