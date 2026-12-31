package com.theveloper.pixelplay.data.playlist.imports

/** A song as another service describes it. */
data class ImportTrack(val title: String, val artist: String, val durationMs: Long = 0L)

/** Playlist files as written by Exportify, TuneMyMusic, Soundiiz and similar. */
internal object PlaylistCsv {
    private val TITLE = listOf("track name", "title", "song", "name")
    private val ARTIST = listOf("artist name(s)", "artist name", "artists", "artist")
    private val DURATION = listOf("track duration (ms)", "duration (ms)", "duration_ms")
    private val PLAYLIST = listOf("playlist name", "playlist")

    /** Tracks by playlist name, in file order. Null when this is not a list of songs. */
    fun parse(text: String, fallbackName: String): Map<String, List<ImportTrack>>? {
        val rows = rows(text.removePrefix("\uFEFF"))
        val header = rows.firstOrNull()?.map { it.trim().lowercase() } ?: return null
        fun column(names: List<String>) = names.firstNotNullOfOrNull { name -> header.indexOf(name).takeIf { it >= 0 } }
        val title = column(TITLE) ?: return null
        val artist = column(ARTIST) ?: return null
        val duration = column(DURATION)
        val playlist = column(PLAYLIST)
        val result = LinkedHashMap<String, MutableList<ImportTrack>>()
        rows.drop(1).forEach { row ->
            val name = row.getOrNull(title)?.trim().orEmpty()
            if (name.isEmpty()) return@forEach
            val list = playlist?.let { row.getOrNull(it)?.trim() }?.ifEmpty { null } ?: fallbackName
            result.getOrPut(list) { mutableListOf() } += ImportTrack(
                title = name,
                // Several artists come in one cell, and the first one is enough to find the song.
                artist = row.getOrNull(artist).orEmpty().split(',', ';').first().trim(),
                durationMs = duration?.let { row.getOrNull(it)?.trim()?.toLongOrNull() } ?: 0L,
            )
        }
        return result.takeIf { it.isNotEmpty() }
    }

    /** Quoted cells may hold separators, line breaks and doubled quotes. */
    private fun rows(text: String): List<List<String>> {
        val firstLine = text.lineSequence().firstOrNull().orEmpty()
        val separator = if (firstLine.count { it == ';' } > firstLine.count { it == ',' }) ';' else ','
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val cell = StringBuilder()
        var quoted = false
        var i = 0
        fun endRow() {
            row += cell.toString()
            cell.clear()
            if (row.any { it.isNotBlank() }) rows += row
            row = mutableListOf()
        }
        while (i < text.length) {
            val c = text[i]
            when {
                quoted && c == '"' && text.getOrNull(i + 1) == '"' -> { cell.append('"'); i++ }
                c == '"' && (quoted || cell.isEmpty()) -> quoted = !quoted
                quoted -> cell.append(c)
                c == separator -> { row += cell.toString(); cell.clear() }
                c == '\n' -> endRow()
                c == '\r' -> Unit
                else -> cell.append(c)
            }
            i++
        }
        endRow()
        return rows
    }
}
