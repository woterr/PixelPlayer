package com.theveloper.pixelplay.data.ai.voice

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * A playback action the in-app Gemini assistant asked PixelPlayer to perform.
 *
 * Gemini never touches the player directly: it maps the spoken request onto one
 * of these commands, and [com.theveloper.pixelplay.presentation.voice.VoiceCommandRunner]
 * executes them against [com.theveloper.pixelplay.presentation.viewmodel.PlayerViewModel].
 * Keeping the command set explicit means the model cannot invent an action the
 * app does not support, and every executed command is a normal player call that
 * behaves exactly like the equivalent UI interaction.
 */
sealed interface VoiceCommand {

    data class PlaySong(val query: String) : VoiceCommand
    data class QueueSong(val query: String, val playNext: Boolean) : VoiceCommand
    data class PlayAlbum(val query: String) : VoiceCommand
    data class PlayArtist(val query: String) : VoiceCommand
    data class PlayPlaylist(val query: String) : VoiceCommand

    data object PlayFavorites : VoiceCommand
    data object ShuffleLibrary : VoiceCommand

    data object Pause : VoiceCommand
    data object Resume : VoiceCommand
    data object SkipNext : VoiceCommand
    data object SkipPrevious : VoiceCommand
    data object ToggleFavorite : VoiceCommand

    data class SetShuffle(val enabled: Boolean) : VoiceCommand
    data class SetRepeat(val mode: String) : VoiceCommand
    data class SetVolume(val percent: Int) : VoiceCommand
    data class Seek(val positionSeconds: Int?, val offsetSeconds: Int?) : VoiceCommand

    data class StartJam(val mode: String? = null) : VoiceCommand
    data class JoinJam(val code: String?) : VoiceCommand
    data object LeaveJam : VoiceCommand
    data object SyncLyrics : VoiceCommand
    data object WhoIsListening : VoiceCommand

    companion object {
        /**
         * Largest tool payload accepted from the model. A spoken request never
         * needs more than a couple of actions; the cap keeps a hallucinated
         * fan-out from queueing half the library.
         */
        const val MAX_COMMANDS = 4

        /** Maps a Gemini `functionCall` onto a command, or null when unknown. */
        fun fromFunctionCall(name: String, args: JsonObject): VoiceCommand? {
            val query = args.stringArg("query")
                ?: args.stringArg("song")
                ?: args.stringArg("album")
                ?: args.stringArg("artist")
                ?: ""
            return when (name) {
                "play_song" -> query.takeIf { it.isNotBlank() }?.let(::PlaySong)
                "queue_song" -> query.takeIf { it.isNotBlank() }?.let {
                    QueueSong(query = it, playNext = args.booleanArg("play_next") == true)
                }
                "play_album" -> query.takeIf { it.isNotBlank() }?.let(::PlayAlbum)
                "play_artist" -> query.takeIf { it.isNotBlank() }?.let(::PlayArtist)
                "play_playlist" -> (args.stringArg("playlist") ?: query)
                    .takeIf { it.isNotBlank() }
                    ?.let(::PlayPlaylist)
                "play_favorites" -> PlayFavorites
                "shuffle_library" -> ShuffleLibrary
                "pause_playback" -> Pause
                "resume_playback" -> Resume
                "skip_next" -> SkipNext
                "skip_previous" -> SkipPrevious
                "toggle_favorite" -> ToggleFavorite
                "set_shuffle" -> SetShuffle(enabled = args.booleanArg("enabled") ?: true)
                "set_repeat" -> SetRepeat(mode = args.stringArg("mode") ?: "off")
                "set_volume" -> SetVolume(percent = args.intArg("percent") ?: 50)
                "seek" -> Seek(
                    positionSeconds = args.intArg("position_seconds"),
                    offsetSeconds = args.intArg("offset_seconds"),
                ).takeIf { it.positionSeconds != null || it.offsetSeconds != null }
                "start_jam" -> StartJam(mode = args.stringArg("mode"))
                "join_jam" -> {
                    val raw = args.stringArg("code") ?: query
                    JoinJam(code = com.theveloper.pixelplay.data.jam.JamCode.normalize(raw)
                        .takeIf(com.theveloper.pixelplay.data.jam.JamCode::isValid))
                }
                "leave_jam" -> LeaveJam
                "sync_lyrics" -> SyncLyrics
                "who_is_listening" -> WhoIsListening
                else -> null
            }
        }
    }
}

private fun JsonObject.stringArg(key: String): String? =
    this[key]?.jsonPrimitive?.contentOrNullSafe()?.trim()?.takeIf { it.isNotEmpty() }

private fun JsonObject.booleanArg(key: String): Boolean? =
    runCatching { this[key]?.jsonPrimitive?.booleanOrNull }.getOrNull()

private fun JsonObject.intArg(key: String): Int? =
    runCatching { this[key]?.jsonPrimitive?.intOrNull }.getOrNull()

@Suppress("NOTHING_TO_INLINE")
private inline fun kotlinx.serialization.json.JsonPrimitive.contentOrNullSafe(): String? =
    runCatching { content }.getOrNull()
