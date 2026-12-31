package com.theveloper.pixelplay.data.jam

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class JamPlaybackClockTest {

    private val track = JamTrackRef(
        provider = "youtube",
        youtubeId = "abc123",
        title = "Song",
        artist = "Artist",
    ).normalized()

    @Test
    fun `interpolates while playing`() {
        val playback = JamPlayback(
            track = track,
            positionMs = 10_000,
            isPlaying = true,
            updatedAt = 1_000_000,
        )

        val position = JamPlaybackClock.expectedPositionMs(
            playback = playback,
            serverOffsetMs = 500,
            nowWallMs = 1_003_000,
        )

        assertEquals(13_500, position)
    }

    @Test
    fun `freezes while paused`() {
        val playback = JamPlayback(
            track = track,
            positionMs = 42_000,
            isPlaying = false,
            updatedAt = 1_000_000,
        )

        assertEquals(
            42_000,
            JamPlaybackClock.expectedPositionMs(playback, serverOffsetMs = 0, nowWallMs = 9_999_999),
        )
    }

    @Test
    fun `ignores negative elapsed time`() {
        val playback = JamPlayback(
            track = track,
            positionMs = 5_000,
            isPlaying = true,
            updatedAt = 2_000_000,
        )

        assertEquals(
            5_000,
            JamPlaybackClock.expectedPositionMs(playback, serverOffsetMs = 0, nowWallMs = 1_000_000),
        )
    }
}
