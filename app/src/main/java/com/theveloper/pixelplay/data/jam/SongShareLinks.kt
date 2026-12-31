package com.theveloper.pixelplay.data.jam

import com.theveloper.pixelplay.data.links.AppLinks
import com.theveloper.pixelplay.data.model.Song
import java.net.URLEncoder

object SongShareLinks {
    fun youtubeUrl(song: Song): String? =
        song.youTubeId?.takeIf { it.isNotBlank() }
            ?.let { "https://music.youtube.com/watch?v=$it" }

    fun youtubeSearchUrl(song: Song): String {
        val query = listOf(song.title, song.displayArtist)
            .filter { it.isNotBlank() }
            .joinToString(" ")
        val encoded = URLEncoder.encode(query, "UTF-8")
        return "https://music.youtube.com/search?q=$encoded"
    }

    fun appLink(song: Song): String? =
        song.youTubeId?.takeIf { it.isNotBlank() }?.let(AppLinks::track)
            ?: song.id.takeIf { it.toLongOrNull() != null }?.let(AppLinks::song)

    fun bestLink(song: Song): String = youtubeUrl(song) ?: youtubeSearchUrl(song)
}
