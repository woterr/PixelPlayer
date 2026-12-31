package com.theveloper.pixelplay.data.ai.voice

import com.theveloper.pixelplay.data.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceCommandMatcherTest {

    @Test
    fun queryVariantsRemoveArtistTailParenthesesAndFillers() {
        val variants = VoiceCommandParser.queryVariants("Chammak Challo (From \"Ra One\") by Akon on YouTube Music")

        assertTrue(variants.any { it == "chammak challo by akon" })
        assertTrue(variants.any { it == "chammak challo" })
        assertTrue(variants.any { !it.contains("youtube") && !it.contains("ra one") })
    }

    @Test
    fun exactTitleRanksAboveLongerTitles() {
        val songs = listOf(
            song("Chammak Challo Reprise"),
            song("Chammak Challo"),
            song("Chammak Challo (Remix)", artist = "Akon"),
        )

        val ranked = VoiceCommandParser.rankSongs("play chammak challo", songs)

        assertEquals("Chammak Challo", ranked.first().title)
    }

    @Test
    fun misheardTitleStillMatchesTheLibrarySong() {
        val songs = listOf(
            song("Blinding Lights", artist = "The Weeknd"),
            song("Chammak Challo", artist = "Akon"),
            song("Challa", artist = "A. R. Rahman"),
        )

        val ranked = VoiceCommandParser.rankSongs("chamak chalo", songs, minimumScore = 560)

        assertEquals("Chammak Challo", ranked.first().title)
    }

    @Test
    fun titlePlusArtistQueryFindsTheSong() {
        val songs = listOf(
            song("Blinding Lights", artist = "The Weeknd"),
            song("Lights", artist = "Ellie Goulding"),
        )

        val ranked = VoiceCommandParser.rankSongs("blinding lights by the weeknd", songs)

        assertEquals("Blinding Lights", ranked.first().title)
    }

    @Test
    fun unrelatedSongScoresZero() {
        val songs = listOf(song("Bohemian Rhapsody", artist = "Queen"))

        assertTrue(VoiceCommandParser.rankSongs("chammak challo", songs).isEmpty())
    }

    @Test
    fun scoreNameMatchesAlbumsAndArtists() {
        val variants = VoiceCommandParser.queryVariants("after hours").map(VoiceCommandParser::normalize)

        assertTrue(VoiceCommandParser.scoreName("After Hours", variants) >= 1_000)
        assertTrue(VoiceCommandParser.scoreName("After Hours (Deluxe)", variants) > 0)
        assertEquals(0, VoiceCommandParser.scoreName("Beauty Behind the Madness", variants))
    }

    private fun song(
        title: String,
        artist: String = "Artist",
        album: String = "Album",
    ) = Song(
        id = "$title-$artist",
        title = title,
        artist = artist,
        artistId = 1L,
        album = album,
        albumId = 1L,
        path = "",
        contentUriString = "",
        albumArtUriString = null,
        duration = 0L,
        mimeType = null,
        bitrate = null,
        sampleRate = null,
    )
}
