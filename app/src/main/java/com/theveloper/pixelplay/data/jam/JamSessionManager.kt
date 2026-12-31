package com.theveloper.pixelplay.data.jam

import com.theveloper.pixelplay.data.model.Lyrics
import com.theveloper.pixelplay.data.model.Song
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID

@Singleton
class JamSessionManager @Inject constructor(
    private val backend: JamBackend,
    private val preferences: JamPreferences,
    private val trackResolver: JamTrackResolver,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val isConfigured: Boolean get() = backend.isConfigured
    val myUid: String? get() = backend.myUid
    val session: StateFlow<JamSession?> = backend.session
    val connection: StateFlow<JamConnectionState> = backend.connection
    val serverTimeOffsetMs: StateFlow<Long> = backend.serverTimeOffsetMs
    val displayName: Flow<String> = preferences.displayName
    val lastCode: Flow<String> = preferences.lastCode

    val state: StateFlow<JamSessionState> =
        combine(backend.session, backend.connection) { session, connection ->
            when {
                connection is JamConnectionState.Error -> JamSessionState.Error(connection.message)
                session != null -> JamSessionState.Active(session)
                connection is JamConnectionState.Connecting -> JamSessionState.Connecting()
                else -> JamSessionState.Idle
            }
        }.stateIn(scope, SharingStarted.Eagerly, JamSessionState.Idle)

    val currentSession: JamSession? get() = backend.session.value
    val isHost: Boolean get() = currentSession?.isHost == true
    val isController: Boolean get() = currentSession?.isController == true
    val currentSongKey: String? get() = currentSession?.playback?.track?.key

    suspend fun createRoom(displayName: String, mode: JamMode): Result<String> {
        val clean = displayName.trim().ifBlank { "Host" }
        val result = backend.createRoom(clean, mode)
        result.getOrNull()?.let { preferences.setLastCode(it) }
        return result
    }

    suspend fun joinRoom(code: String, displayName: String): Result<Unit> {
        val normalized = JamCode.normalize(code)
        val result = backend.joinRoom(normalized, displayName.trim().ifBlank { "Listener" })
        if (result.isSuccess) preferences.setLastCode(normalized)
        return result
    }

    suspend fun leaveRoom() = backend.leaveRoom()

    suspend fun endRoom() = backend.endRoom()

    suspend fun addTrack(song: Song, playNext: Boolean = false) {
        addTrack(trackResolver.toRef(song), playNext)
    }

    suspend fun addTrack(track: JamTrackRef, playNext: Boolean = false) {
        val uid = myUid ?: return
        backend.addToQueue(
            JamQueueItem(
                itemId = UUID.randomUUID().toString(),
                track = track.normalized(),
                addedBy = uid,
                addedAt = System.currentTimeMillis(),
                playNext = playNext,
            )
        )
    }

    suspend fun removeTrack(itemId: String) = backend.removeFromQueue(itemId)

    suspend fun voteSkip(itemId: String) = backend.voteSkip(itemId)

    suspend fun publishPlayback(track: JamTrackRef, positionMs: Long, isPlaying: Boolean) {
        if (!isController) return
        backend.updatePlayback(
            JamPlayback(
                track = track.normalized(),
                positionMs = positionMs.coerceAtLeast(0L),
                isPlaying = isPlaying,
            )
        )
    }

    suspend fun publishLyrics(trackKey: String, lyrics: Lyrics) {
        val uid = myUid.orEmpty()
        backend.publishLyrics(
            trackKey = trackKey,
            lyrics = JamLyrics(
                lrc = JamLyricsCodec.encode(lyrics),
                quality = JamLyricsCodec.quality(lyrics).name,
                updatedAt = System.currentTimeMillis(),
                updatedBy = uid,
            ),
        )
    }

    suspend fun setMode(mode: JamMode) {
        if (!isHost) return
        backend.setMode(mode)
    }

    suspend fun transferHost(uid: String) {
        if (!isHost) return
        backend.transferHost(uid)
    }

    fun trackRef(song: Song): JamTrackRef = trackResolver.toRef(song)

    suspend fun resolveTrack(ref: JamTrackRef): Song? = trackResolver.resolve(ref)

    suspend fun saveDisplayName(name: String) = preferences.setDisplayName(name)

    fun expectedPositionMs(playback: JamPlayback, nowWallMs: Long = System.currentTimeMillis()): Long =
        JamPlaybackClock.expectedPositionMs(playback, serverTimeOffsetMs.value, nowWallMs)
}
