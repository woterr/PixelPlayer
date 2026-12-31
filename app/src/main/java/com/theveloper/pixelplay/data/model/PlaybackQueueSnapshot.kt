package com.theveloper.pixelplay.data.model

import kotlinx.serialization.Serializable

@Serializable
data class PlaybackQueueItemSnapshot(
    val mediaId: String,
    val uri: String,
    val title: String? = null,
    val artist: String? = null,
    val albumTitle: String? = null,
    val artworkUri: String? = null,
    val durationMs: Long? = null,
)

@Serializable
data class PlaybackQueueSnapshot(
    val items: List<PlaybackQueueItemSnapshot>,
    val currentMediaId: String? = null,
    val currentIndex: Int = 0,
    val currentPositionMs: Long = 0L,
    val playWhenReady: Boolean = false,
    val repeatMode: Int = 0,
    val shuffleEnabled: Boolean = false,
    val savedAtEpochMs: Long = System.currentTimeMillis(),
) {
    /**
     * True when the process died in the middle of a song moments ago, so playback should go on.
     * After a reboot, or when the app is opened hours later, the queue comes back paused.
     */
    fun wasInterrupted(nowMs: Long, uptimeMs: Long): Boolean {
        val age = nowMs - savedAtEpochMs
        return playWhenReady && age in 0..INTERRUPTION_WINDOW_MS && age < uptimeMs
    }
}

private const val INTERRUPTION_WINDOW_MS = 60_000L
