package com.theveloper.pixelplay.data.jam

import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Used until a Firebase project is attached. It keeps the Jam UI explorable
 * and reports a clear error instead of crashing on a missing Firebase app.
 */
class UnconfiguredJamBackend @Inject constructor() : JamBackend {
    private val _session = MutableStateFlow<JamSession?>(null)
    private val _connection = MutableStateFlow<JamConnectionState>(JamConnectionState.Idle)
    private val _serverOffset = MutableStateFlow(0L)

    override val isConfigured: Boolean = false
    override val myUid: String? = null
    override val session: StateFlow<JamSession?> = _session.asStateFlow()
    override val connection: StateFlow<JamConnectionState> = _connection.asStateFlow()
    override val serverTimeOffsetMs: StateFlow<Long> = _serverOffset.asStateFlow()

    override suspend fun createRoom(displayName: String, mode: JamMode): Result<String> =
        failure()

    override suspend fun joinRoom(code: String, displayName: String): Result<Unit> =
        failure()

    override suspend fun leaveRoom() = Unit
    override suspend fun endRoom() = Unit
    override suspend fun updatePlayback(playback: JamPlayback) = Unit
    override suspend fun addToQueue(item: JamQueueItem) = Unit
    override suspend fun removeFromQueue(itemId: String) = Unit
    override suspend fun voteSkip(itemId: String) = Unit
    override suspend fun publishLyrics(trackKey: String, lyrics: JamLyrics) = Unit
    override suspend fun setMode(mode: JamMode) = Unit
    override suspend fun transferHost(uid: String) = Unit

    private fun <T> failure(): Result<T> = Result.failure(
        IllegalStateException("Pixel Jam is not configured. Add the Firebase project first.")
    )
}
