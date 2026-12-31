package com.theveloper.pixelplay.data.links

import com.google.common.truth.Truth.assertThat
import com.theveloper.pixelplay.data.preferences.CoverShape
import com.theveloper.pixelplay.data.preferences.DesignTheme
import org.junit.jupiter.api.Test

class AppLinksTest {
    private val track = AppLink.Track("eVli-tstM5E")

    @Test
    fun `every form of a YouTube song link opens the song`() {
        listOf(
            "https://music.youtube.com/watch?v=eVli-tstM5E&si=abc",
            "https://www.youtube.com/watch?list=PLx&v=eVli-tstM5E",
            "http://m.youtube.com/watch?v=eVli-tstM5E",
            "https://youtu.be/eVli-tstM5E?t=10",
            "https://youtube.com/shorts/eVli-tstM5E",
            "HTTPS://Music.YouTube.com/watch?v=eVli-tstM5E",
            AppLinks.track("eVli-tstM5E"),
        ).forEach { assertThat(AppLinks.parse(it)).isEqualTo(track) }
    }

    @Test
    fun `pages, names and searches are told apart`() {
        assertThat(AppLinks.parse("https://music.youtube.com/playlist?list=PLabc")).isEqualTo(AppLink.Page("VLPLabc"))
        assertThat(AppLinks.parse("https://music.youtube.com/browse/MPREb_x")).isEqualTo(AppLink.Page("MPREb_x"))
        assertThat(AppLinks.parse("https://www.youtube.com/channel/UCabc/videos")).isEqualTo(AppLink.Page("UCabc"))
        assertThat(AppLinks.parse("https://www.youtube.com/@taylorswift")).isEqualTo(AppLink.Handle("@taylorswift"))
        assertThat(AppLinks.parse("https://music.youtube.com/search?q=tame+impala")).isEqualTo(AppLink.Search("tame impala"))
    }

    @Test
    fun `the app's own links survive a round trip`() {
        assertThat(AppLinks.parse(AppLinks.page("UCabc", play = true))).isEqualTo(AppLink.Page("UCabc", play = true))
        assertThat(AppLinks.parse(AppLinks.playlist("a b/ü?", play = true))).isEqualTo(AppLink.Playlist("a b/ü?", play = true))
        assertThat(AppLinks.parse(AppLinks.album(-16000000000001))).isEqualTo(AppLink.Album(-16000000000001))
        assertThat(AppLinks.parse(AppLinks.artist(7, play = true))).isEqualTo(AppLink.Artist(7, play = true))
        assertThat(AppLinks.parse(AppLinks.song("42"))).isEqualTo(AppLink.Song("42"))
    }

    @Test
    fun `other sites and broken links are refused`() {
        listOf(
            "https://evil.com/watch?v=eVli-tstM5E",
            "https://youtube.com.evil.com/watch?v=eVli-tstM5E",
            "https://www.youtube.com/watch?v=short",
            "https://www.youtube.com/",
            "pixelplay://page/..%2F..%2Fx",
            "pixelplay://unknown/1",
            "content://media/1",
            "",
        ).forEach { assertThat(AppLinks.parse(it)).isNull() }
    }

    @Test
    fun `a link is found inside shared text`() {
        assertThat(AppLinks.find("Listen to Espresso (https://youtu.be/eVli-tstM5E).")).isEqualTo(track)
        assertThat(AppLinks.find("see https://example.com and https://youtu.be/eVli-tstM5E")).isEqualTo(track)
        assertThat(AppLinks.find("no link here")).isNull()
    }

    @Test
    fun `a shared theme opens and a broken one does not`() {
        val theme = DesignTheme(seed = 0xFF123456.toInt(), cover = CoverShape.HEART)
        assertThat(AppLinks.parse(AppLinks.theme(theme))).isEqualTo(AppLink.Theme(theme.encode()))
        assertThat(AppLinks.parse("pixelplay://theme/nonsense")).isNull()
    }
}
