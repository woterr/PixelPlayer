package com.theveloper.pixelplay.data.youtube

import com.google.common.truth.Truth.assertThat
import io.mockk.mockk
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Test

/** Cut down from a live answer to "sabrina carpenter espresso". */
class YouTubeSearchParserTest {
    private val client = InnerTubeClient(mockk(relaxed = true), mockk(relaxed = true))

    private fun row(title: String, subtitle: String, extra: String) = """
        {"musicResponsiveListItemRenderer":{$extra,"flexColumns":[
          {"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"$title"}]}}},
          {"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[$subtitle]}}}]}}"""

    private fun browse(id: String, type: String) = """
        "navigationEndpoint":{"browseEndpoint":{"browseId":"$id","browseEndpointContextSupportedConfigs":
        {"browseEndpointContextMusicConfig":{"pageType":"MUSIC_PAGE_TYPE_$type"}}}}"""

    private val sabrina = """{"text":"Sabrina Carpenter",${browse("UCsabrina", "ARTIST")}}"""
    private val root = Json.parseToJsonElement(
        """{"contents":[
        ${row("Espresso", """$sabrina,{"text":" • "},{"text":"2:56"}""", """"playlistItemData":{"videoId":"abcdefghijk"}""")},
        ${row("Short n' Sweet", """{"text":"Album"},{"text":" • "},$sabrina""", browse("MPREb_1", "ALBUM") + ""","overlay":{"watchEndpoint":{"videoId":"zzzzzzzzzzz"}}""")},
        ${row("Sabrina Carpenter", """{"text":"Artist"}""", browse("UCsabrina", "ARTIST"))},
        ${row("Workout", """{"text":"Playlist"}""", browse("VLPL1", "PLAYLIST"))},
        ${row("A podcast", """{"text":"Podcast"}""", browse("MPSP1", "PODCAST_SHOW_DETAIL_PAGE"))}
        ]}"""
    ).jsonObject

    private fun menu(vararg pages: String) = """"menu":{"menuRenderer":{"items":[${
        pages.joinToString { """{"menuNavigationItemRenderer":{"navigationEndpoint":{"browseEndpoint":{"browseId":"$it"}}}}""" }
    }]}}"""

    @Test
    fun `a row without links takes its album and artist from the menu`() {
        fun parse(subtitle: String, vararg pages: String) = client.parseSongRows(
            Json.parseToJsonElement("""{"contents":[${row("In the End", subtitle, """"playlistItemData":{"videoId":"abcdefghijk"},${menu(*pages)}""")}]}""").jsonObject,
        ).single()

        val song = parse("""{"text":"Linkin Park"},{"text":" • "},{"text":"1999"},{"text":" • "},{"text":"3:37"}""", "MPREb_1", "UClp", "MPTCx")
        assertThat(song.album).isEqualTo("1999")
        assertThat(song.albumBrowseId).isEqualTo("MPREb_1")
        assertThat(song.artists).containsExactly(YouTubeArtistCredit("Linkin Park", "UClp"))
        assertThat(song.durationSeconds).isEqualTo(217)

        val video = parse("""{"text":"Linkin Park"},{"text":" • "},{"text":"3:37"}""", "UClp")
        assertThat(video.album).isNull()
        assertThat(video.albumBrowseId).isNull()

        val onAlbumPage = parse("""{"text":"3:05"},{"text":" • "},{"text":"612M plays"}""", "UClp")
        assertThat(onAlbumPage.artists).isEmpty()
        assertThat(onAlbumPage.artist).isEqualTo("Unknown artist")
    }

    @Test
    fun `an album that carries a video id is not listed as a song`() {
        val songs = client.parseSongRows(root)
        assertThat(songs.map { it.title }).containsExactly("Espresso")
        assertThat(songs.single().artist).isEqualTo("Sabrina Carpenter")
        assertThat(songs.single().durationSeconds).isEqualTo(176)
        assertThat(songs.single().artists).containsExactly(YouTubeArtistCredit("Sabrina Carpenter", "UCsabrina"))
    }

    @Test
    fun `albums artists and playlists are told apart and podcasts left out`() {
        val found = client.parseCollections(root)
        assertThat(found.map { it.kind to it.browseId }).containsExactly(
            YouTubeCollection.Kind.ALBUM to "MPREb_1",
            YouTubeCollection.Kind.ARTIST to "UCsabrina",
            YouTubeCollection.Kind.PLAYLIST to "VLPL1",
        ).inOrder()
        assertThat(found.first().artistName).isEqualTo("Sabrina Carpenter")
    }

    @Test
    fun `an artist page has its facts, songs and shelves`() {
        fun card(title: String, subtitle: String, link: String) =
            """{"musicTwoRowItemRenderer":{"title":{"runs":[{"text":"$title"}]},"subtitle":{"runs":[{"text":"$subtitle"}]},$link}}"""
        fun shelf(title: String, vararg cards: String) = """{"musicCarouselShelfRenderer":{"header":
            {"musicCarouselShelfBasicHeaderRenderer":{"title":{"runs":[{"text":"$title"}]}}},"contents":[${cards.joinToString(",")}]}}"""
        val page = client.parseArtist(
            Json.parseToJsonElement(
                """{"header":{"musicImmersiveHeaderRenderer":{"title":{"runs":[{"text":"Sabrina Carpenter"}]},
                "monthlyListenerCount":{"runs":[{"text":"206M monthly audience"}]},
                "thumbnail":{"musicThumbnailRenderer":{"thumbnail":{"thumbnails":[{"url":"https://x/a=w816-h340-p-l90-rj"}]}}}}},
                "contents":[{"musicShelfRenderer":{"title":{"runs":[{"text":"Top songs","navigationEndpoint":{"browseEndpoint":{"browseId":"VLOLAK"}}}]},
                "contents":[${row("Espresso", sabrina, """"playlistItemData":{"videoId":"abcdefghijk"}""")}]}},
                ${shelf("Albums", card("Short n' Sweet", "2024", browse("MPREb_1", "ALBUM")))},
                ${shelf("Videos", card("Espresso", "2B views", """"navigationEndpoint":{"watchEndpoint":{"videoId":"abcdefghijk"}}"""))},
                ${shelf("Podcasts", card("Talk", "", browse("MPSP1", "PODCAST_SHOW_DETAIL_PAGE")))},
                {"musicDescriptionShelfRenderer":{"description":{"runs":[{"text":"A singer."}]}}}]}"""
            ).jsonObject
        )!!
        assertThat(page.name).isEqualTo("Sabrina Carpenter")
        assertThat(page.about).isEqualTo("A singer.")
        assertThat(page.audience).isEqualTo("206M monthly audience")
        assertThat(page.artworkUrl).isEqualTo("https://x/a=w1080-h810-p-l90-rj")
        assertThat(page.topTracks.map { it.title }).containsExactly("Espresso")
        assertThat(page.allSongsId).isEqualTo("VLOLAK")
        assertThat(page.shelves.map { it.title }).containsExactly("Albums", "Videos").inOrder()
        assertThat(page.shelves[0].collections.single().browseId).isEqualTo("MPREb_1")
        assertThat(page.shelves[1].videos.single().videoId).isEqualTo("abcdefghijk")
    }

    @Test
    fun `featured playlists must share a real word with the query`() {
        assertThat(client.sharesWord("short n sweet", "Bollywood Romantic Moments")).isFalse()
        assertThat(client.sharesWord("short n sweet", "Rock N Roll")).isFalse()
        assertThat(client.sharesWord("work out", "Workout Beats")).isTrue()
    }

    @Test
    fun `a page's name and artist come from its description and header`() {
        val album = Json.parseToJsonElement(
            """{"microformat":{"microformatDataRenderer":{"title":"Currents","description":"Album • Tame Impala",
            "thumbnail":{"thumbnails":[{"url":"small"},{"url":"big"}]}}},
            "h":{"musicResponsiveHeaderRenderer":{"title":{"runs":[{"text":"Currents"}]},"straplineTextOne":{"runs":[{"text":"Tame Impala"}]}}}}"""
        ).jsonObject
        assertThat(client.parsePage("MPREb_1", album)).isEqualTo(
            YouTubeCollection("MPREb_1", "Currents", "Album • Tame Impala", "Tame Impala", "big", YouTubeCollection.Kind.ALBUM)
        )
        assertThat(client.parsePage("VLPL1", album)?.artistName).isNull()
        assertThat(client.parsePage("UCx", Json.parseToJsonElement("{}").jsonObject)).isNull()
    }

    @Test
    fun `the next page of a playlist is found and suggestions are not followed`() {
        val more = """{"continuationItemRenderer":{"continuationEndpoint":{"continuationCommand":{"token":"%s"}}}}"""
        fun token(json: String) = client.playlistContinuationToken(Json.parseToJsonElement(json))
        assertThat(token("""{"a":{"musicPlaylistShelfRenderer":{"contents":[${more.format("one")}]}}}""")).isEqualTo("one")
        assertThat(token("""{"b":[{"appendContinuationItemsAction":{"continuationItems":[${more.format("two")}]}}]}""")).isEqualTo("two")
        assertThat(
            token("""{"continuations":[{"nextContinuationData":{"continuation":"x"}}],"a":{"musicPlaylistShelfRenderer":{"contents":[]}}}""")
        ).isNull()
    }
}
