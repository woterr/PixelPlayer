package com.theveloper.pixelplay.presentation.voice

import androidx.media3.common.Player
import com.theveloper.pixelplay.data.ai.voice.VoiceCommand
import com.theveloper.pixelplay.data.model.Album
import com.theveloper.pixelplay.data.model.Artist
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.presentation.viewmodel.PlayerViewModel
import kotlinx.coroutines.flow.first

/** A saved playlist resolved to its songs, in the playlist's own order. */
data class VoicePlaylist(
    val id: String,
    val name: String,
    val songs: List<Song>,
)

/** Library lookups the voice runner needs; implemented by the voice view model. */
interface VoiceLibraryLookup {
    suspend fun songs(query: String, limit: Int): List<Song>
    suspend fun album(query: String): Album?
    suspend fun artist(query: String): Artist?
    suspend fun playlist(query: String): VoicePlaylist?
}

/** Jam and lyric actions the voice runner can delegate to the voice view model. */
interface VoiceJamHost {
    suspend fun startJam(): String
    suspend fun joinJam(code: String?): String
    suspend fun leaveJam(): String
    suspend fun syncLyrics(): String
    suspend fun whoIsListening(): String
}

/**
 * Executes Gemini's [VoiceCommand]s through the same [PlayerViewModel] API the
 * UI uses, so voice playback builds the same queues, updates the same media
 * session and shows the same player state as tapping a song.
 *
 * Commands are best-effort: one failing action reports its own message and the
 * remaining actions still run.
 */
class VoiceCommandRunner(
    private val player: PlayerViewModel,
    private val library: VoiceLibraryLookup,
    private val jamHost: VoiceJamHost? = null,
) {
    private val jams = jamHost?.takeIf { com.theveloper.pixelplay.data.preferences.FeatureFlagsRepository.JAM_AVAILABLE }

    private companion object {
        const val MAX_SONG_RESULTS = 10
        const val MAX_REPEAT_STEPS = 3
        const val JAM_UNAVAILABLE = "Pixel Jam is not available in this build."
    }

    suspend fun run(commands: List<VoiceCommand>): String {
        if (commands.isEmpty()) return "Nothing to play"
        val messages = mutableListOf<String>()
        var index = 0
        while (index < commands.size) {
            val command = commands[index]
            // "play X and queue Y" arrives as two commands, but starting playback
            // builds its queue asynchronously. Running QueueSong right after the
            // play call would append to the *old* queue and then be replaced when
            // the new one lands. Collect consecutive queue commands and build the
            // playback context in one player call instead.
            val queuedAfterPlay = if (
                command is VoiceCommand.PlaySong || command is VoiceCommand.PlayPlaylist
            ) {
                commands.drop(index + 1).takeWhile { it is VoiceCommand.QueueSong }
                    .filterIsInstance<VoiceCommand.QueueSong>()
            } else {
                emptyList()
            }
            val advance = 1 + queuedAfterPlay.size
            val result = runCatching {
                when {
                    command is VoiceCommand.PlaySong && queuedAfterPlay.isNotEmpty() ->
                        playSongWithQueue(command, queuedAfterPlay)
                    command is VoiceCommand.PlayPlaylist && queuedAfterPlay.isNotEmpty() ->
                        playPlaylist(command, queuedAfterPlay)
                    else -> execute(command)
                }
            }
            messages += result.getOrElse { error ->
                error.message?.takeIf { it.isNotBlank() } ?: "Action failed"
            }
            index += advance
        }
        return messages.filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "Done" }
    }

    private data class ResolvedQueue(
        val next: List<Song>,
        val appended: List<Song>,
        val unmatched: List<String>,
    )

    private suspend fun resolveQueued(queued: List<VoiceCommand.QueueSong>): ResolvedQueue {
        val resolved = queued.map { item ->
            item to library.songs(item.query, MAX_SONG_RESULTS).firstOrNull()
        }
        return ResolvedQueue(
            next = resolved.filter { (item, match) -> item.playNext && match != null }.map { it.second!! },
            appended = resolved.filter { (item, match) -> !item.playNext && match != null }.map { it.second!! },
            unmatched = resolved.filter { (_, match) -> match == null }.map { (item, _) -> item.query },
        )
    }

    private suspend fun playSongWithQueue(
        command: VoiceCommand.PlaySong,
        queued: List<VoiceCommand.QueueSong>,
    ): String {
        val song = library.songs(command.query, MAX_SONG_RESULTS).firstOrNull()
            ?: return "No song matched \"${command.query}\""

        val resolved = resolveQueued(queued)

        // playNext entries stay in the order they were spoken; the rest append.
        player.showAndPlaySong(
            song = song,
            contextSongs = listOf(song) + resolved.next + resolved.appended,
            queueName = "Voice",
        )

        return buildList {
            add("Playing ${song.title}")
            resolved.next.forEach { add("Playing ${it.title} next") }
            resolved.appended.forEach { add("Queued ${it.title}") }
            resolved.unmatched.forEach { add("No song matched \"$it\"") }
        }.joinToString(" · ")
    }

    private suspend fun playPlaylist(
        command: VoiceCommand.PlayPlaylist,
        queued: List<VoiceCommand.QueueSong> = emptyList(),
    ): String {
        val playlist = library.playlist(command.query)
            ?: return "No playlist matched \"${command.query}\""
        if (playlist.songs.isEmpty()) {
            return "Playlist ${playlist.name} is empty"
        }

        val resolved = resolveQueued(queued)
        // "play the playlist and add X next" inserts X after the first track;
        // appended tracks go after the whole playlist so its order survives.
        val songs = buildList {
            if (resolved.next.isEmpty()) {
                addAll(playlist.songs)
            } else {
                add(playlist.songs.first())
                addAll(resolved.next)
                addAll(playlist.songs.drop(1))
            }
            addAll(resolved.appended)
        }

        player.playSongs(
            songsToPlay = songs,
            startSong = songs.first(),
            queueName = playlist.name,
            playlistId = playlist.id,
        )

        return buildList {
            add("Playing playlist ${playlist.name} (${playlist.songs.size} songs)")
            resolved.next.forEach { add("Playing ${it.title} next") }
            resolved.appended.forEach { add("Queued ${it.title}") }
            resolved.unmatched.forEach { add("No song matched \"$it\"") }
        }.joinToString(" · ")
    }

    private suspend fun execute(command: VoiceCommand): String = when (command) {
        is VoiceCommand.PlaySong -> {
            val song = library.songs(command.query, MAX_SONG_RESULTS).firstOrNull()
                ?: return "No song matched \"${command.query}\""
            player.showAndPlaySong(song)
            "Playing ${song.title}"
        }

        is VoiceCommand.QueueSong -> {
            val song = library.songs(command.query, MAX_SONG_RESULTS).firstOrNull()
                ?: return "No song matched \"${command.query}\""
            if (command.playNext) {
                player.addSongNextToQueue(song)
                "Playing ${song.title} next"
            } else {
                player.addSongToQueue(song)
                "Queued ${song.title}"
            }
        }

        is VoiceCommand.PlayAlbum -> {
            val album = library.album(command.query)
                ?: return "No album matched \"${command.query}\""
            player.playAlbum(album)
            "Playing ${album.title}"
        }

        is VoiceCommand.PlayArtist -> {
            val artist = library.artist(command.query)
                ?: return "No artist matched \"${command.query}\""
            player.playArtist(artist)
            "Playing ${artist.name}"
        }

        is VoiceCommand.PlayPlaylist -> playPlaylist(command)

        VoiceCommand.PlayFavorites -> {
            player.shuffleFavoriteSongs()
            "Playing liked songs"
        }

        VoiceCommand.ShuffleLibrary -> {
            player.shuffleAllSongs()
            "Shuffling your library"
        }

        VoiceCommand.Pause -> {
            if (player.stablePlayerState.first().isPlaying) {
                player.playPause()
                "Paused"
            } else {
                "Already paused"
            }
        }

        VoiceCommand.Resume -> {
            if (player.stablePlayerState.first().isPlaying) {
                "Already playing"
            } else {
                player.playPause()
                "Resumed"
            }
        }

        VoiceCommand.SkipNext -> {
            player.nextSong()
            "Next track"
        }

        VoiceCommand.SkipPrevious -> {
            player.previousSong()
            "Previous track"
        }

        VoiceCommand.ToggleFavorite -> {
            val wasFavorite = player.stablePlayerState.first().currentSong?.isFavorite == true
            player.toggleFavorite()
            if (wasFavorite) "Removed from liked songs" else "Added to liked songs"
        }

        is VoiceCommand.SetShuffle -> {
            if (player.stablePlayerState.first().isShuffleEnabled != command.enabled) {
                player.toggleShuffle()
            }
            if (command.enabled) "Shuffle on" else "Shuffle off"
        }

        is VoiceCommand.SetRepeat -> applyRepeatMode(command.mode)

        is VoiceCommand.SetVolume -> {
            val percent = command.percent.coerceIn(0, 100)
            player.setTrackVolume(percent / 100f)
            "Volume $percent%"
        }

        is VoiceCommand.Seek -> applySeek(command)

        is VoiceCommand.StartJam -> jams?.startJam() ?: JAM_UNAVAILABLE
        is VoiceCommand.JoinJam -> jams?.joinJam(command.code) ?: JAM_UNAVAILABLE
        VoiceCommand.LeaveJam -> jams?.leaveJam() ?: JAM_UNAVAILABLE
        VoiceCommand.SyncLyrics -> jamHost?.syncLyrics() ?: JAM_UNAVAILABLE
        VoiceCommand.WhoIsListening -> jams?.whoIsListening() ?: JAM_UNAVAILABLE
    }

    private suspend fun applyRepeatMode(mode: String): String {
        val target = when (mode.trim().lowercase()) {
            "all", "queue" -> Player.REPEAT_MODE_ALL
            "one", "track", "song" -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
        repeat(MAX_REPEAT_STEPS) {
            if (player.stablePlayerState.first().repeatMode == target) return@repeat
            player.cycleRepeatMode()
        }
        return when (target) {
            Player.REPEAT_MODE_ALL -> "Repeat all"
            Player.REPEAT_MODE_ONE -> "Repeat one"
            else -> "Repeat off"
        }
    }

    private suspend fun applySeek(command: VoiceCommand.Seek): String {
        val duration = player.stablePlayerState.first().totalDuration
        val targetMs = when {
            command.positionSeconds != null -> command.positionSeconds * 1000L
            command.offsetSeconds != null ->
                player.currentPlaybackPosition.value + command.offsetSeconds * 1000L
            else -> return "Nothing to seek"
        }.coerceAtLeast(0L).let { if (duration > 0L) it.coerceAtMost(duration) else it }
        player.seekTo(targetMs)
        return "Seeked to ${targetMs / 1000}s"
    }
}
