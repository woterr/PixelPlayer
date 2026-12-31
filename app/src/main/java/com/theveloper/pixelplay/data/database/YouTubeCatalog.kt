package com.theveloper.pixelplay.data.database

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/**
 * The YouTube page behind a made-up artist or album id. Those ids are one-way hashes of the
 * name, so without this row an artist opened from the player leads nowhere.
 */
@Entity(tableName = "youtube_entities")
data class YouTubeEntityRow(
    @PrimaryKey val id: Long,
    @ColumnInfo(name = "name") val name: String,
    @ColumnInfo(name = "browse_id") val browseId: String?,
    /** Album artist; null for an artist. */
    @ColumnInfo(name = "artist_name") val artistName: String? = null,
    @ColumnInfo(name = "artwork_url") val artworkUrl: String? = null,
)

/**
 * A YouTube song that was played but is not part of the library. Lets Stats, Daily Mix and
 * Recently Played name it without listing every streamed song in the library.
 */
@Entity(
    tableName = "streamed_songs",
    indices = [Index("artist_id"), Index("last_played")],
)
data class StreamedSongEntity(
    @PrimaryKey val id: Long,
    val title: String,
    val artist: String,
    @ColumnInfo(name = "artist_id") val artistId: Long,
    val album: String,
    @ColumnInfo(name = "album_id") val albumId: Long,
    @ColumnInfo(name = "content_uri") val contentUri: String,
    @ColumnInfo(name = "artwork_url") val artworkUrl: String?,
    @ColumnInfo(name = "duration_ms") val durationMs: Long,
    @ColumnInfo(name = "last_played") val lastPlayed: Long,
)

@Dao
interface YouTubeCatalogDao {
    @Upsert
    suspend fun upsertEntities(rows: List<YouTubeEntityRow>)

    @Query("SELECT * FROM youtube_entities WHERE id = :id")
    suspend fun entity(id: Long): YouTubeEntityRow?

    @Upsert
    suspend fun upsertSong(song: StreamedSongEntity)

    @Query("SELECT * FROM streamed_songs")
    suspend fun allSongs(): List<StreamedSongEntity>

    @Query("SELECT * FROM streamed_songs WHERE id IN (:ids)")
    fun songsByIds(ids: List<Long>): Flow<List<StreamedSongEntity>>

    @Query("SELECT artist FROM streamed_songs WHERE artist_id = :artistId LIMIT 1")
    suspend fun artistName(artistId: Long): String?

    /** Stats keep two years of plays; a song outside the newest [keep] is no longer looked up. */
    @Query(
        """DELETE FROM streamed_songs WHERE id NOT IN
           (SELECT id FROM streamed_songs ORDER BY last_played DESC LIMIT :keep)"""
    )
    suspend fun trimSongs(keep: Int)
}
