package com.theveloper.pixelplay.data.playlist.imports

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.preferences.PlaylistPreferencesRepository
import com.theveloper.pixelplay.data.youtube.SongLinkResolver
import com.theveloper.pixelplay.data.youtube.YouTubeLibraryMirror
import com.theveloper.pixelplay.data.youtube.YouTubeRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import timber.log.Timber

/** Rebuilds playlists from elsewhere with the same songs on YouTube Music. */
@Singleton
class PlaylistImporter @Inject constructor(
    @ApplicationContext private val context: Context,
    private val spotify: SpotifyClient,
    private val resolver: SongLinkResolver,
    private val youTube: YouTubeRepository,
    private val mirror: YouTubeLibraryMirror,
    private val playlists: PlaylistPreferencesRepository,
) {
    sealed interface State {
        data object Idle : State
        data class Working(val name: String, val done: Int, val total: Int) : State
        data class Finished(val imported: Int, val missing: List<ImportTrack>) : State
        data class Failed(val reason: Reason) : State
    }

    enum class Reason { OFFLINE, NOT_A_PLAYLIST, SPOTIFY_REFUSED, NOTHING_FOUND }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()

    // Outlives the screen: a long playlist takes a minute or two.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    fun importSpotify(chosen: List<SpotifyPlaylist>) = start {
        chosen.associate { playlist ->
            _state.value = State.Working(playlist.name, 0, playlist.trackCount)
            playlist.name to spotify.tracks(playlist.id)
        }
    }

    fun importFile(file: Uri) = start {
        val text = context.contentResolver.openInputStream(file)?.use { it.readBytes().decodeToString() }.orEmpty()
        PlaylistCsv.parse(text, fallbackName = fileName(file)) ?: emptyMap()
    }

    fun reset() {
        if (job?.isActive != true) _state.value = State.Idle
    }

    fun cancel() {
        job?.cancel()
        _state.value = State.Idle
    }

    private fun start(load: suspend () -> Map<String, List<ImportTrack>>) {
        if (job?.isActive == true) return
        job = scope.launch {
            _state.value = State.Working("", 0, 0)
            try {
                val lists = load().filterValues { it.isNotEmpty() }
                _state.value = if (lists.isEmpty()) State.Failed(Reason.NOT_A_PLAYLIST) else import(lists)
            } catch (e: SpotifyClient.RequestException) {
                Timber.w(e, "Spotify refused the import")
                _state.value = State.Failed(Reason.SPOTIFY_REFUSED)
            } catch (e: IOException) {
                Timber.w(e, "Import failed")
                _state.value = State.Failed(Reason.OFFLINE)
            }
        }
    }

    private suspend fun import(lists: Map<String, List<ImportTrack>>): State {
        var imported = 0
        val missing = mutableListOf<ImportTrack>()
        lists.forEach { (name, tracks) ->
            val found = match(name, tracks)
            val songs = found.filterNotNull().distinctBy { it.id }
            tracks.filterIndexedTo(missing) { index, _ -> found[index] == null }
            if (songs.isEmpty()) return@forEach
            mirror.saveMissing(songs)
            playlists.createPlaylist(name = name, songIds = songs.map { it.id })
            imported += songs.size
        }
        return if (imported == 0) State.Failed(Reason.NOTHING_FOUND) else State.Finished(imported, missing)
    }

    /** In the order of [tracks], with null for songs that were not found. */
    private suspend fun match(name: String, tracks: List<ImportTrack>): List<Song?> = coroutineScope {
        _state.value = State.Working(name, 0, tracks.size)
        val gate = Semaphore(PARALLEL_SEARCHES)
        val done = AtomicInteger()
        tracks.map { track ->
            async {
                gate.withPermit {
                    resolver.match(track.title, track.artist, track.durationMs)?.let(youTube::toSong)
                        .also { _state.value = State.Working(name, done.incrementAndGet(), tracks.size) }
                }
            }
        }.awaitAll()
    }

    private fun fileName(file: Uri): String {
        val name = context.contentResolver.query(file, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
        return name?.substringBeforeLast('.')?.replace('_', ' ')?.trim()?.ifEmpty { null } ?: "Playlist"
    }

    private companion object {
        const val PARALLEL_SEARCHES = 4
    }
}
