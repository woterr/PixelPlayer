package com.theveloper.pixelplay.data.playlist.imports

import com.google.common.truth.Truth.assertThat
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Test

class PlaylistCsvTest {
    @Test
    fun `reads an Exportify file with quotes, commas and several artists`() {
        val text = "\uFEFF\"Track URI\",\"Track Name\",\"Artist Name(s)\",\"Track Duration (ms)\"\r\n" +
            "\"spotify:track:1\",\"Hello, \"\"World\"\"\",\"First,Second\",\"201000\"\r\n"
        assertThat(PlaylistCsv.parse(text, "Mine"))
            .containsExactly("Mine", listOf(ImportTrack("Hello, \"World\"", "First", 201_000L)))
    }

    @Test
    fun `splits a TuneMyMusic file into its playlists`() {
        val text = "Track name,Artist name,Album,Playlist name\nA,X,,One\nB,Y,,Two\nC,X,,One\n"
        val lists = PlaylistCsv.parse(text, "file")!!
        assertThat(lists.keys).containsExactly("One", "Two").inOrder()
        assertThat(lists["One"]!!.map { it.title }).containsExactly("A", "C").inOrder()
    }

    @Test
    fun `accepts semicolons and refuses other files`() {
        assertThat(PlaylistCsv.parse("Title;Artist\nA;X", "f")).containsExactly("f", listOf(ImportTrack("A", "X")))
        assertThat(PlaylistCsv.parse("date,amount\n1,2", "f")).isNull()
        assertThat(PlaylistCsv.parse("", "f")).isNull()
    }

    @Test
    fun `reads Spotify entries in the new and the old form but no podcasts`() {
        fun entry(text: String) = SpotifyClient.parseTrack(Json.parseToJsonElement(text).jsonObject)
        val track = """{"type":"track","name":"A","duration_ms":1000,"artists":[{"name":"X"},{"name":"Y"}]}"""
        assertThat(entry("""{"item":$track}""")).isEqualTo(ImportTrack("A", "X", 1_000L))
        assertThat(entry("""{"track":$track}""")).isEqualTo(ImportTrack("A", "X", 1_000L))
        assertThat(entry("""{"item":{"type":"episode","name":"P"}}""")).isNull()
        assertThat(entry("""{"item":null}""")).isNull()
    }
}
