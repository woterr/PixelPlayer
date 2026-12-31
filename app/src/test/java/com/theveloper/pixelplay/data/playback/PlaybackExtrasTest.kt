package com.theveloper.pixelplay.data.playback

import com.google.common.truth.Truth.assertThat
import com.theveloper.pixelplay.data.model.PlaybackQueueSnapshot
import com.theveloper.pixelplay.data.model.Song
import org.junit.jupiter.api.Test

class PlaybackExtrasTest {
    private fun song(id: String, title: String = "T$id", artist: String = "A") =
        Song.emptySong().copy(id = id, title = title, artist = artist)

    @Test
    fun `autoplay leaves out queued songs and other versions of the seed`() {
        val seed = song("1", title = "Espresso", artist = "Sabrina Carpenter")
        val radio = listOf(song("2"), song("9", "ESPRESSO", "Sabrina Carpenter"), song("3"), song("3"), song("4"), song("5"))
        assertThat(AutoplayRadio.pickNew(radio, setOf("1", "2"), seed, limit = 2).map { it.id })
            .containsExactly("3", "4").inOrder()
    }

    private val body = """[
        {"videoID":"other","segments":[{"segment":[0,99],"videoDuration":200,"actionType":"skip"}]},
        {"videoID":"abc","segments":[
          {"segment":[180.5,200],"videoDuration":200.0,"actionType":"skip","category":"music_offtopic"},
          {"segment":[0,12.25],"videoDuration":200.0,"actionType":"skip","category":"music_offtopic"},
          {"segment":[50,60],"videoDuration":200.0,"actionType":"mute"}]}]"""

    @Test
    fun `only this video's skippable parts are used`() {
        val segments = SponsorBlock.parse(body, "abc")
        assertThat(segments.map { it.startMs to it.endMs }).containsExactly(0L to 12_250L, 180_500L to 200_000L).inOrder()
        assertThat(SponsorBlock.skipTarget(segments, 3_000, 200_400)).isEqualTo(12_250)
        assertThat(SponsorBlock.skipTarget(segments, 55_000, 200_400)).isNull()
    }

    @Test
    fun `marks for another cut of the video are ignored`() {
        assertThat(SponsorBlock.skipTarget(SponsorBlock.parse(body, "abc"), 3_000, 176_000)).isNull()
    }

    @Test
    fun `only a hash prefix leaves the device`() {
        assertThat(SponsorBlock.hashPrefix("dQw4w9WgXcQ")).hasLength(4)
    }

    @Test
    fun `playback goes on only after an interruption moments ago`() {
        val playing = PlaybackQueueSnapshot(items = emptyList(), playWhenReady = true, savedAtEpochMs = 1_000_000)
        assertThat(playing.wasInterrupted(nowMs = 1_010_000, uptimeMs = 5_000_000)).isTrue()
        // Rebooted since: the snapshot is older than the uptime.
        assertThat(playing.wasInterrupted(nowMs = 1_040_000, uptimeMs = 20_000)).isFalse()
        assertThat(playing.wasInterrupted(nowMs = 9_000_000, uptimeMs = 50_000_000)).isFalse()
        assertThat(playing.copy(playWhenReady = false).wasInterrupted(1_010_000, 5_000_000)).isFalse()
    }
}
