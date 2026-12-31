package com.theveloper.pixelplay.data.youtube

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class SongLinkResolverTest {
    private fun track(id: String, title: String, artist: String, seconds: Int?) =
        YouTubeTrack(videoId = id, title = title, artist = artist, durationSeconds = seconds)

    private fun match(vararg tracks: YouTubeTrack) =
        SongLinkResolver.bestMatch("Espresso", "Sabrina Carpenter", 175_000L, tracks.toList())?.videoId

    @Test
    fun `prefers the exact title over a remix`() {
        assertThat(
            match(
                track("remix", "Espresso Double Shot", "Sabrina Carpenter", 200),
                track("right", "Espresso", "Sabrina Carpenter", 176),
            )
        ).isEqualTo("right")
    }

    @Test
    fun `rejects the same title by another artist with another length`() {
        assertThat(match(track("wrong", "Espresso", "Someone Else", 240))).isNull()
    }

    @Test
    fun `accepts an unknown artist when title and length agree`() {
        assertThat(match(track("ok", "Espresso (Official Audio)", "Topic", 175))).isEqualTo("ok")
    }

    @Test
    fun `matches titles in other scripts`() {
        val hit = SongLinkResolver.bestMatch(
            "तुम ही हो", "Arijit Singh", 0L, listOf(track("hi", "तुम ही हो", "Arijit Singh", 262))
        )
        assertThat(hit?.videoId).isEqualTo("hi")
    }
}
