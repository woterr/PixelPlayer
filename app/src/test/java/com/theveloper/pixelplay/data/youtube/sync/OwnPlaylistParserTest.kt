package com.theveloper.pixelplay.data.youtube.sync

import com.google.common.truth.Truth.assertThat
import com.theveloper.pixelplay.data.youtube.InnerTubeClient
import io.mockk.mockk
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Test

class OwnPlaylistParserTest {
    private val client = InnerTubeClient(mockk(relaxed = true), mockk(relaxed = true))

    private fun parse(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    private fun row(video: String, title: String = video) = """
        {"musicResponsiveListItemRenderer":{"playlistItemData":{"videoId":"$video","playlistSetVideoId":"set-$video"},"flexColumns":[
          {"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"$title","navigationEndpoint":{"watchEndpoint":{"videoId":"$video"}}}]}}},
          {"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Someone"}]}}}]}}"""

    private fun page(rows: String, extra: String = "") =
        parse("""{"contents":{"musicPlaylistShelfRenderer":{"contents":[$rows]}}$extra}""")

    private val header = ""","header":{"musicEditablePlaylistDetailHeaderRenderer":{}}"""

    @Test
    fun `an own playlist has everything needed to change it`() {
        val list = client.parseOwnPlaylist(listOf(page(row("aaaaaaaaaaa"), header)), hasMore = false)
        assertThat(list.videoIds).containsExactly("aaaaaaaaaaa")
        assertThat(list.setVideoIds).containsExactly("aaaaaaaaaaa", "set-aaaaaaaaaaa")
        assertThat(list.isComplete).isTrue()
        assertThat(list.isEditable).isTrue()
    }

    @Test
    fun `a page that could not be read to the end or at all is not complete`() {
        assertThat(client.parseOwnPlaylist(listOf(page(row("aaaaaaaaaaa"))), hasMore = true).isComplete).isFalse()
        assertThat(client.parseOwnPlaylist(listOf(parse("{}")), hasMore = false).isComplete).isFalse()
    }

    @Test
    fun `suggestions on an empty playlist are not its songs`() {
        val empty = parse("""{"contents":{"messageRenderer":{}},"more":{"musicShelfRenderer":{"contents":[${row("bbbbbbbbbbb")}]}}}""")
        val list = client.parseOwnPlaylist(listOf(empty), hasMore = false)
        assertThat(list.videoIds).isEmpty()
        assertThat(list.isComplete).isTrue()
    }

    @Test
    fun `library rows are playlists and nothing else`() {
        fun tile(id: String, title: String) = """{"musicTwoRowItemRenderer":{"title":{"runs":[{"text":"$title"}]},
            "navigationEndpoint":{"browseEndpoint":{"browseId":"$id"}}}}"""
        val root = parse("""{"items":[${tile("VLPL1", "Mine")},${tile("MPREb_1", "An album")},{"musicTwoRowItemRenderer":{"title":{"runs":[{"text":"New playlist"}]}}}]}""")
        assertThat(client.parseLibraryPlaylists(root).map { it.playlistId to it.title }).containsExactly("PL1" to "Mine")
    }

    @Test
    fun `an anonymous answer is recognized`() {
        fun answer(value: String) = parse("""{"responseContext":{"serviceTrackingParams":[{"service":"GFEEDBACK","params":[{"key":"logged_in","value":"$value"}]}]}}""")
        assertThat(client.isSignedOut(answer("0"))).isTrue()
        assertThat(client.isSignedOut(answer("1"))).isFalse()
        assertThat(client.isSignedOut(parse("{}"))).isFalse()
    }
}
