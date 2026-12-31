package com.theveloper.pixelplay.data.jam

/**
 * Converts an authoritative room playback snapshot into the position a listener
 * should be at right now. The room timestamp is server time; callers pass the
 * measured server offset so device clock skew never enters the calculation.
 */
object JamPlaybackClock {
    fun expectedPositionMs(
        playback: JamPlayback,
        serverOffsetMs: Long,
        nowWallMs: Long = System.currentTimeMillis(),
    ): Long {
        if (playback.track == null) return 0L
        val base = playback.positionMs.coerceAtLeast(0L)
        if (!playback.isPlaying) return base
        val elapsed = (nowWallMs + serverOffsetMs - playback.updatedAt).coerceAtLeast(0L)
        return base + elapsed
    }
}
