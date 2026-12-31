package com.theveloper.pixelplay.data.ai.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceCommandParserTest {

    // ------------------------------------------------------------ multi-command

    @Test
    fun parsesPlayAndQueueFromOneSentence() {
        val commands = VoiceCommandParser.parse("play chammak challo and queue blinding lights")

        assertEquals(
            listOf(
                VoiceCommand.PlaySong("chammak challo"),
                VoiceCommand.QueueSong("blinding lights", playNext = false),
            ),
            commands,
        )
    }

    @Test
    fun parsesPlayAndAddToQueue() {
        assertEquals(
            listOf(
                VoiceCommand.PlaySong("blinding lights"),
                VoiceCommand.QueueSong("chammak challo", playNext = false),
            ),
            VoiceCommandParser.parse("Play blinding lights and add chammak challo to the queue"),
        )
    }

    @Test
    fun parsesPlayAndAddToQueueWithoutArticle() {
        assertEquals(
            listOf(
                VoiceCommand.PlaySong("blinding lights"),
                VoiceCommand.QueueSong("chammak challo", playNext = false),
            ),
            VoiceCommandParser.parse("play blinding lights and add chammak challo to queue"),
        )
    }

    @Test
    fun parseBestPrefersTheHypothesisWithMoreActions() {
        val parsed = VoiceCommandParser.parseBest(
            listOf(
                "play blinding lights",
                "play blinding lights and add chammak challo to the queue",
                "play blinding lights and I want to add chammak challo to queue",
            ),
        )

        assertEquals(
            "play blinding lights and add chammak challo to the queue",
            parsed?.transcript,
        )
        assertEquals(
            listOf(
                VoiceCommand.PlaySong("blinding lights"),
                VoiceCommand.QueueSong("chammak challo", playNext = false),
            ),
            parsed?.commands,
        )
    }

    @Test
    fun parsesPlaylistRequestsAsPlaylists() {
        assertEquals(
            VoiceCommand.PlayPlaylist("gym"),
            VoiceCommandParser.parse("play my gym playlist").single(),
        )
        assertEquals(
            VoiceCommand.PlayPlaylist("gym"),
            VoiceCommandParser.parse("start the gym playlist").single(),
        )
        assertEquals(
            VoiceCommand.PlayPlaylist("road trip"),
            VoiceCommandParser.parse("play playlist road trip").single(),
        )
        assertEquals(
            VoiceCommand.PlayPlaylist("gym"),
            VoiceCommandParser.parse("play my gym playlist on shuffle").single(),
        )
    }

    @Test
    fun parsesPlaylistAndQueueTogether() {
        assertEquals(
            listOf(
                VoiceCommand.PlayPlaylist("gym"),
                VoiceCommand.QueueSong("chammak challo", playNext = false),
            ),
            VoiceCommandParser.parse("play my gym playlist and add chammak challo to the queue"),
        )
    }

    @Test
    fun keepsPlaylistNameOutOfQueueQuery() {
        assertEquals(
            VoiceCommand.QueueSong("blinding lights", playNext = true),
            VoiceCommandParser.parse("add blinding lights to the queue next").single(),
        )
        assertEquals(
            VoiceCommand.QueueSong("blinding lights", playNext = false),
            VoiceCommandParser.parse("queue up blinding lights as well").single(),
        )
    }

    @Test
    fun splitsOnThenAndCommasOnlyWhenTheNextPartIsACommand() {
        assertEquals(
            listOf(
                VoiceCommand.PlaySong("chammak challo"),
                VoiceCommand.QueueSong("blinding lights", playNext = true),
            ),
            VoiceCommandParser.parse("play chammak challo, queue blinding lights next"),
        )
        assertEquals(
            listOf(VoiceCommand.PlaySong("chammak challo"), VoiceCommand.Pause),
            VoiceCommandParser.parse("play chammak challo and then pause"),
        )
    }

    @Test
    fun keepsNaturalTransportControlsInsideMultiActionRequests() {
        assertEquals(
            listOf(
                VoiceCommand.SkipNext,
                VoiceCommand.QueueSong("blinding lights", playNext = false),
            ),
            VoiceCommandParser.parse("play the next song and add blinding lights to the queue"),
        )
        assertEquals(
            listOf(VoiceCommand.Pause, VoiceCommand.PlaySong("chammak challo")),
            VoiceCommandParser.parse("pause it and play chammak challo"),
        )
    }

    @Test
    fun keepsAmpersandsAndAndInsideSongTitles() {
        assertEquals(
            listOf(VoiceCommand.PlaySong("rock and roll")),
            VoiceCommandParser.parse("play rock and roll"),
        )
        assertEquals(
            listOf(VoiceCommand.PlaySong("rock and roll")),
            VoiceCommandParser.parse("play rock & roll"),
        )
    }

    // ------------------------------------------------------------ playback

    @Test
    fun parsesTransportControls() {
        assertEquals(VoiceCommand.Pause, VoiceCommandParser.parse("pause").single())
        assertEquals(VoiceCommand.Pause, VoiceCommandParser.parse("stop the music").single())
        assertEquals(VoiceCommand.Resume, VoiceCommandParser.parse("resume").single())
        assertEquals(VoiceCommand.Resume, VoiceCommandParser.parse("continue playing").single())
        assertEquals(VoiceCommand.Resume, VoiceCommandParser.parse("play").single())
        assertEquals(VoiceCommand.SkipNext, VoiceCommandParser.parse("skip").single())
        assertEquals(VoiceCommand.SkipNext, VoiceCommandParser.parse("next track").single())
        assertEquals(VoiceCommand.SkipPrevious, VoiceCommandParser.parse("go back").single())
        assertEquals(VoiceCommand.SkipPrevious, VoiceCommandParser.parse("play previous song").single())
    }

    @Test
    fun parsesNaturalTransportPhrasesAsControls() {
        listOf(
            "play the next song",
            "play next song",
            "play the next one",
            "skip to the next song",
            "go to the next track",
            "move to the next song",
            "play the next song, please",
            "play the next song for me",
            "can you play the next song for me",
        ).forEach { phrase ->
            assertEquals(phrase, VoiceCommand.SkipNext, VoiceCommandParser.parse(phrase).single())
        }

        listOf(
            "play the previous song",
            "play previous track",
            "play the previous one",
            "go back to the previous song",
            "go to the previous track",
            "skip backward",
            "skip back",
            "play the previous track for me",
        ).forEach { phrase ->
            assertEquals(phrase, VoiceCommand.SkipPrevious, VoiceCommandParser.parse(phrase).single())
        }

        listOf(
            "pause the song",
            "pause it",
            "stop playing",
            "stop it",
            "pause please",
            "pause it for me",
        ).forEach { phrase ->
            assertEquals(phrase, VoiceCommand.Pause, VoiceCommandParser.parse(phrase).single())
        }

        listOf(
            "resume the song",
            "resume playing",
            "continue the music",
            "start playing",
            "start the music",
            "unpause the music",
        ).forEach { phrase ->
            assertEquals(phrase, VoiceCommand.Resume, VoiceCommandParser.parse(phrase).single())
        }
    }

    @Test
    fun keepsSongsWithControlWordsOnTheSongPath() {
        assertEquals(
            VoiceCommand.PlaySong("next to me"),
            VoiceCommandParser.parse("play next to me").single(),
        )
        assertEquals(
            VoiceCommand.PlaySong("next episode"),
            VoiceCommandParser.parse("play the next episode").single(),
        )
        assertEquals(
            VoiceCommand.PlaySong("last dance"),
            VoiceCommandParser.parse("play last dance").single(),
        )
        assertEquals(
            VoiceCommand.PlaySong("back in black"),
            VoiceCommandParser.parse("play back in black").single(),
        )
        assertEquals(
            VoiceCommand.PlaySong("back"),
            VoiceCommandParser.parse("play back").single(),
        )
    }

    @Test
    fun parsesLibraryActions() {
        assertEquals(VoiceCommand.PlayFavorites, VoiceCommandParser.parse("play my liked songs").single())
        assertEquals(VoiceCommand.PlayFavorites, VoiceCommandParser.parse("play favorites").single())
        assertEquals(VoiceCommand.ToggleFavorite, VoiceCommandParser.parse("like this song").single())
        assertEquals(VoiceCommand.ToggleFavorite, VoiceCommandParser.parse("remove from favorites").single())
    }

    // ------------------------------------------------------------ shuffling/repeat

    @Test
    fun distinguishesShuffleOnFromShuffleLibrary() {
        assertEquals(VoiceCommand.SetShuffle(true), VoiceCommandParser.parse("shuffle on").single())
        assertEquals(VoiceCommand.SetShuffle(false), VoiceCommandParser.parse("turn shuffle off").single())
        assertEquals(VoiceCommand.ShuffleLibrary, VoiceCommandParser.parse("shuffle").single())
        assertEquals(VoiceCommand.ShuffleLibrary, VoiceCommandParser.parse("shuffle my library").single())
        assertEquals(VoiceCommand.ShuffleLibrary, VoiceCommandParser.parse("play my songs on shuffle").single())
    }

    @Test
    fun parsesRepeatModes() {
        assertEquals(VoiceCommand.SetRepeat("one"), VoiceCommandParser.parse("repeat this song").single())
        assertEquals(VoiceCommand.SetRepeat("one"), VoiceCommandParser.parse("repeat one").single())
        assertEquals(VoiceCommand.SetRepeat("all"), VoiceCommandParser.parse("repeat all").single())
        assertEquals(VoiceCommand.SetRepeat("all"), VoiceCommandParser.parse("repeat").single())
        assertEquals(VoiceCommand.SetRepeat("off"), VoiceCommandParser.parse("stop repeating").single())
    }

    // ------------------------------------------------------------ numeric commands

    @Test
    fun parsesVolume() {
        assertEquals(VoiceCommand.SetVolume(40), VoiceCommandParser.parse("volume 40").single())
        assertEquals(VoiceCommand.SetVolume(65), VoiceCommandParser.parse("set volume to 65 percent").single())
        assertEquals(VoiceCommand.SetVolume(0), VoiceCommandParser.parse("mute").single())
        assertEquals(VoiceCommand.SetVolume(100), VoiceCommandParser.parse("volume 250").single())
    }

    @Test
    fun parsesSeekPositionsAndOffsets() {
        assertEquals(
            VoiceCommand.Seek(positionSeconds = 90, offsetSeconds = null),
            VoiceCommandParser.parse("seek to 1:30").single(),
        )
        assertEquals(
            VoiceCommand.Seek(positionSeconds = null, offsetSeconds = 30),
            VoiceCommandParser.parse("skip ahead 30 seconds").single(),
        )
        assertEquals(
            VoiceCommand.Seek(positionSeconds = null, offsetSeconds = -10),
            VoiceCommandParser.parse("rewind 10 seconds").single(),
        )
        assertEquals(
            VoiceCommand.Seek(positionSeconds = 0, offsetSeconds = null),
            VoiceCommandParser.parse("restart").single(),
        )
    }

    // ------------------------------------------------------------ lookups

    @Test
    fun parsesAlbumAndArtistRequests() {
        assertEquals(
            VoiceCommand.PlayAlbum("after hours"),
            VoiceCommandParser.parse("play album after hours").single(),
        )
        assertEquals(
            VoiceCommand.PlayAlbum("the after hours"),
            VoiceCommandParser.parse("play the after hours album").single(),
        )
        assertEquals(
            VoiceCommand.PlayArtist("the weeknd"),
            VoiceCommandParser.parse("play songs by the weeknd").single(),
        )
        assertEquals(
            VoiceCommand.PlayArtist("ar rahman"),
            VoiceCommandParser.parse("play artist ar rahman").single(),
        )
    }

    @Test
    fun parsesQueueVariants() {
        assertEquals(
            VoiceCommand.QueueSong("blinding lights", playNext = true),
            VoiceCommandParser.parse("queue blinding lights next").single(),
        )
        assertEquals(
            VoiceCommand.QueueSong("blinding lights", playNext = true),
            VoiceCommandParser.parse("play blinding lights next").single(),
        )
        assertEquals(
            VoiceCommand.QueueSong("blinding lights", playNext = false),
            VoiceCommandParser.parse("add blinding lights to the queue").single(),
        )
        assertEquals(
            VoiceCommand.QueueSong("blinding lights", playNext = false),
            VoiceCommandParser.parse("queue blinding lights").single(),
        )
    }

    @Test
    fun stripsPolitePrefixesAndSourceSuffixes() {
        assertEquals(
            VoiceCommand.PlaySong("chammak challo"),
            VoiceCommandParser.parse("hey pixelplay, can you please play chammak challo on YouTube Music").single(),
        )
    }

    @Test
    fun leavesUnknownRequestsForTheModelFallback() {
        assertTrue(VoiceCommandParser.parse("what's the weather").isEmpty())
        assertTrue(VoiceCommandParser.parse("play something").isEmpty())
        assertTrue(VoiceCommandParser.parse("").isEmpty())
    }
}
