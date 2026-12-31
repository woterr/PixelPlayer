package com.theveloper.pixelplay.data.jam

import kotlinx.coroutines.flow.StateFlow

/**
 * Transport seam for Pixel Jam. The Firebase implementation is the production
 * backend; [UnconfiguredJamBackend] keeps the app usable before a Firebase
 * project is attached.
 */
interface JamBackend {
    val isConfigured: Boolean
    val myUid: String?
    val session: StateFlow<JamSession?>
    val connection: StateFlow<JamConnectionState>

    /** Local wall clock minus Firebase server clock, in milliseconds. */
    val serverTimeOffsetMs: StateFlow<Long>

    suspend fun createRoom(displayName: String, mode: JamMode): Result<String>
    suspend fun joinRoom(code: String, displayName: String): Result<Unit>
    suspend fun leaveRoom()
    suspend fun endRoom()

    suspend fun updatePlayback(playback: JamPlayback)
    suspend fun addToQueue(item: JamQueueItem)
    suspend fun removeFromQueue(itemId: String)
    suspend fun voteSkip(itemId: String)
    suspend fun publishLyrics(trackKey: String, lyrics: JamLyrics)
    suspend fun setMode(mode: JamMode)
    suspend fun transferHost(uid: String)
}
