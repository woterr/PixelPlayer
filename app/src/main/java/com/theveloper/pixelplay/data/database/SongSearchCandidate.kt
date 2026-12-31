package com.theveloper.pixelplay.data.database

import androidx.room.ColumnInfo

/** Just the searchable text of a song, light enough to read for a whole library. */
data class SongSearchCandidate(
    @ColumnInfo(name = "id") val id: Long,
    @ColumnInfo(name = "title") val title: String,
    @ColumnInfo(name = "artist_name") val artistName: String,
    @ColumnInfo(name = "album_name") val albumName: String,
)
