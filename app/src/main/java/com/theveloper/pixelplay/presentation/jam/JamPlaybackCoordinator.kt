package com.theveloper.pixelplay.presentation.jam

import com.theveloper.pixelplay.data.jam.JamLyricsCodec
import com.theveloper.pixelplay.data.jam.JamSessionManager
import com.theveloper.pixelplay.data.jam.JamTrackResolver
import com.theveloper.pixelplay.presentation.viewmodel.PlayerViewModel
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Bridges the local player and a Jam room.
 *
 * The host (or any controller in collaborative mode) publishes track, state and
 * position. Every other device resolves the TrackRef locally, starts the same
 * track, and keeps its playhead within ~800 ms using the server-clock
 * interpolation from [JamPlayback].
 */
class JamPlaybackCoordinator(
    private val jam: JamSessionManager,
    private val resolver: JamTrackResolver,
) {
    @Volatile
    private var applyingRemote = false

    private var lastPublishedSessionId: String? = null
    private var lastPublishedKey: String? = null
    private var lastPublishedPlaying: Boolean? = null

    private var lastAppliedKey: String? = null
    private var lastAppliedVersion: Long = -1L
    private var lastAppliedLyricsKey: String? = null
    private var lastPublishedLyricsKey: String? = null

    fun start(scope: CoroutineScope, player: PlayerViewModel) {
        publishChanges(scope, player)
        publishHeartbeat(scope, player)
        applyRemote(scope, player)
        syncLyrics(scope, player)
    }

    private fun publishChanges(scope: CoroutineScope, player: PlayerViewModel) {
        scope.launch {
            player.stablePlayerState.collect { state ->
                if (applyingRemote) return@collect
                val session = jam.session.value ?: return@collect
                if (!session.isController) return@collect
                val song = state.currentSong ?: return@collect
                val ref = jam.trackRef(song)
                val position = player.currentPlaybackPosition.value
                val sessionId = session.room.roomId
                val changed = sessionId != lastPublishedSessionId ||
                    ref.key != lastPublishedKey ||
                    state.isPlaying != lastPublishedPlaying
                if (!changed) return@collect

                lastPublishedSessionId = sessionId
                lastPublishedKey = ref.key
                lastPublishedPlaying = state.isPlaying
                jam.publishPlayback(ref, position, state.isPlaying)
            }
        }
    }

    private fun publishHeartbeat(scope: CoroutineScope, player: PlayerViewModel) {
        scope.launch {
            while (scope.isActive) {
                delay(2_000L)
                if (applyingRemote) continue
                val session = jam.session.value ?: continue
                // Only the host drives the clock; collaborators publish their
                // explicit play/pause/skip actions through publishChanges.
                if (!session.isHost) continue
                val state = player.stablePlayerState.value
                if (!state.isPlaying) continue
                val song = state.currentSong ?: continue
                jam.publishPlayback(
                    track = jam.trackRef(song),
                    positionMs = player.currentPlaybackPosition.value,
                    isPlaying = true,
                )
            }
        }
    }

    private fun syncLyrics(scope: CoroutineScope, player: PlayerViewModel) {
        scope.launch {
            combine(jam.session, player.stablePlayerState) { session, state -> session to state }
                .collect { (session, state) ->
                    if (session == null) return@collect
                    val track = session.playback.track ?: return@collect
                    val song = state.currentSong ?: return@collect
                    if (jam.trackRef(song).key != track.key) return@collect

                    val roomLyrics = session.currentLyrics
                    val local = state.lyrics
                    if (roomLyrics != null && roomLyrics.updatedBy != session.myUid) {
                        val key = "${track.key}:${roomLyrics.updatedAt}:${roomLyrics.quality}"
                        if (key != lastAppliedLyricsKey) {
                            JamLyricsCodec.decode(roomLyrics.lrc)?.let { decoded ->
                                lastAppliedLyricsKey = key
                                player.applyJamLyrics(decoded)
                            }
                        }
                        return@collect
                    }

                    if (local == null) return@collect
                    if (local.synced.isNullOrEmpty() && local.plain.isNullOrEmpty()) return@collect
                    val localQuality = JamLyricsCodec.quality(local).rank
                    val roomQuality = roomLyrics?.qualityEnum()?.rank ?: -1
                    if (roomLyrics == null || localQuality > roomQuality) {
                        val publishKey = "${track.key}:$localQuality"
                        if (publishKey != lastPublishedLyricsKey) {
                            lastPublishedLyricsKey = publishKey
                            jam.publishLyrics(track.key, local)
                        }
                    }
                }
        }
    }

    private fun applyRemote(scope: CoroutineScope, player: PlayerViewModel) {
        scope.launch {
            jam.session.collect { session ->
                if (session == null) {
                    lastAppliedKey = null
                    lastAppliedVersion = -1L
                    return@collect
                }
                val playback = session.playback
                val track = playback.track ?: return@collect
                if (playback.updatedBy.isNotBlank() && playback.updatedBy == session.myUid) {
                    return@collect
                }
                if (playback.version == lastAppliedVersion) return@collect
                lastAppliedVersion = playback.version

                applyingRemote = true
                try {
                    if (track.key != lastAppliedKey) {
                        val song = resolver.resolve(track) ?: return@collect
                        lastAppliedKey = track.key
                        player.showAndPlaySong(song)
                        withTimeoutOrNull(8_000L) {
                            player.stablePlayerState.first { state ->
                                state.currentSong?.id == song.id && !state.isBuffering
                            }
                        }
                        player.seekTo(jam.expectedPositionMs(playback))
                        if (!playback.isPlaying) player.playPause()
                    } else {
                        val expected = jam.expectedPositionMs(playback)
                        val localPosition = player.currentPlaybackPosition.value
                        val localPlaying = player.stablePlayerState.value.isPlaying
                        if (localPlaying != playback.isPlaying) player.playPause()
                        if (abs(localPosition - expected) > 800L) player.seekTo(expected)
                    }
                } finally {
                    // Let the local state settle before the publisher is allowed
                    // to echo these changes back into the room.
                    delay(700L)
                    applyingRemote = false
                }
            }
        }
    }
}
