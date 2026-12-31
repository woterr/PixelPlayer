package com.theveloper.pixelplay.data.links

import com.theveloper.pixelplay.data.preferences.DesignTheme
import com.theveloper.pixelplay.data.jam.JamCode
import java.net.URLEncoder
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Something a link, QR code, NFC tag or shared text can open. */
sealed interface AppLink {
    data class Jam(val code: String) : AppLink

    /** A YouTube song or video. */
    data class Track(val videoId: String) : AppLink

    /** A YouTube Music artist, album or playlist page. */
    data class Page(val browseId: String, val play: Boolean = false) : AppLink

    /** A channel name such as `youtube.com/@name`, which YouTube has to look up. */
    data class Handle(val handle: String) : AppLink

    data class Search(val query: String) : AppLink

    /** Things in this phone's library; the ids mean nothing on another phone. */
    data class Playlist(val id: String, val play: Boolean = false) : AppLink
    data class Song(val id: String) : AppLink

    /** A look for the app; see [DesignTheme.encode]. */
    data class Theme(val code: String) : AppLink
    data class Album(val id: Long, val play: Boolean = false) : AppLink
    data class Artist(val id: Long, val play: Boolean = false) : AppLink
}

object AppLinks {
    const val SCHEME = "pixelplay"
    private val YOUTUBE_HOSTS = setOf("youtube.com", "www.youtube.com", "m.youtube.com", "music.youtube.com")
    private val VIDEO_ID = Regex("[A-Za-z0-9_-]{11}")
    private val PAGE_ID = Regex("[A-Za-z0-9_-]{2,120}")
    private val URL = Regex("""(?:https?|pixelplay)://[^\s<>"]+""", RegexOption.IGNORE_CASE)

    fun track(videoId: String) = "$SCHEME://track?yt=$videoId"
    fun page(browseId: String, play: Boolean = false) = "$SCHEME://page/$browseId" + playSuffix(play)
    fun playlist(id: String, play: Boolean = false) =
        "$SCHEME://playlist/${URLEncoder.encode(id, "UTF-8").replace("+", "%20")}" + playSuffix(play)
    fun song(id: String) = "$SCHEME://song/$id"
    fun theme(theme: DesignTheme) = "$SCHEME://theme/${theme.encode()}"
    fun album(id: Long, play: Boolean = false) = "$SCHEME://album/$id" + playSuffix(play)
    fun artist(id: Long, play: Boolean = false) = "$SCHEME://artist/$id" + playSuffix(play)

    private fun playSuffix(play: Boolean) = if (play) "?play=1" else ""

    /** The same page on the web, for people without the app. */
    fun webPage(browseId: String): String =
        if (browseId.startsWith("VL")) "https://music.youtube.com/playlist?list=${browseId.removePrefix("VL")}"
        else "https://music.youtube.com/browse/$browseId"

    /** The first link in [text] this app can open; apps share links with a title around them. */
    fun find(text: String): AppLink? =
        URL.findAll(text).firstNotNullOfOrNull { parse(it.value.trimEnd('.', ',', ')', '!', '?')) }

    fun parse(link: String): AppLink? {
        val scheme = link.substringBefore("://", "").lowercase()
        // HttpUrl does the splitting and decoding for the app's own scheme too.
        val url = when (scheme) {
            SCHEME -> "https://${link.substringAfter("://")}"
            "http", "https" -> link
            else -> return null
        }.toHttpUrlOrNull() ?: return null
        return if (scheme == SCHEME) own(url) else youTube(url)
    }

    private fun own(url: HttpUrl): AppLink? {
        val id = url.pathSegments.firstOrNull()?.takeIf { it.isNotBlank() }
        val play = url.queryParameter("play") == "1"
        return when (url.host) {
            "jam" -> JamCode.normalize(url.queryParameter("code") ?: id ?: return null)
                .takeIf(JamCode::isValid)?.let(AppLink::Jam)
            "track" -> url.queryParameter("yt")?.takeIf(VIDEO_ID::matches)?.let(AppLink::Track)
            "theme" -> DesignTheme.decode(id)?.let { AppLink.Theme(it.encode()) }
            "page" -> id?.takeIf(PAGE_ID::matches)?.let { AppLink.Page(it, play) }
            "playlist" -> id?.let { AppLink.Playlist(it, play) }
            "song" -> id?.takeIf { it.toLongOrNull() != null }?.let(AppLink::Song)
            "album" -> id?.toLongOrNull()?.let { AppLink.Album(it, play) }
            "artist" -> id?.toLongOrNull()?.let { AppLink.Artist(it, play) }
            else -> null
        }
    }

    private fun youTube(url: HttpUrl): AppLink? {
        val path = url.pathSegments.filter { it.isNotEmpty() }
        val first = path.firstOrNull().orEmpty()
        if (url.host == "youtu.be") return first.takeIf(VIDEO_ID::matches)?.let(AppLink::Track)
        if (url.host !in YOUTUBE_HOSTS) return null
        return when {
            first == "watch" -> url.queryParameter("v")?.takeIf(VIDEO_ID::matches)?.let(AppLink::Track)
            first in setOf("shorts", "live", "embed") -> path.getOrNull(1)?.takeIf(VIDEO_ID::matches)?.let(AppLink::Track)
            first == "playlist" -> url.queryParameter("list")?.takeIf(PAGE_ID::matches)?.let { AppLink.Page("VL$it") }
            first == "channel" || first == "browse" -> path.getOrNull(1)?.takeIf(PAGE_ID::matches)?.let { AppLink.Page(it) }
            first.startsWith("@") -> AppLink.Handle(first)
            first == "search" -> url.queryParameter("q")?.takeIf { it.isNotBlank() }?.let(AppLink::Search)
            first == "results" -> url.queryParameter("search_query")?.takeIf { it.isNotBlank() }?.let(AppLink::Search)
            else -> null
        }
    }
}
