package com.theveloper.pixelplay.data.automation

import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.preferences.PlaylistPreferencesRepository
import com.theveloper.pixelplay.data.repository.MusicRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** What an alarm or a connecting Bluetooth device starts. */
@Serializable
data class MusicSource(
    @SerialName("kind") val kind: Kind = Kind.RESUME,
    @SerialName("playlistId") val playlistId: String? = null,
    @SerialName("shuffle") val shuffle: Boolean = true,
) {
    @Serializable
    enum class Kind {
        /** Goes on where the music stopped. */
        @SerialName("resume") RESUME,
        @SerialName("favorites") FAVORITES,
        @SerialName("playlist") PLAYLIST,
    }

    fun encode(): String = automationJson.encodeToString(serializer(), this)

    companion object {
        fun decode(text: String?): MusicSource? =
            text?.let { runCatching { automationJson.decodeFromString(serializer(), it) }.getOrNull() }
    }
}

internal val automationJson = Json { ignoreUnknownKeys = true }

@Singleton
class MusicSourceLoader @Inject constructor(
    private val music: MusicRepository,
    private val playlists: PlaylistPreferencesRepository,
) {
    /** Empty for [MusicSource.Kind.RESUME], and when the playlist is gone. */
    suspend fun songs(source: MusicSource): List<Song> {
        val songs = when (source.kind) {
            MusicSource.Kind.RESUME -> return emptyList()
            MusicSource.Kind.FAVORITES -> music.getFavoriteSongsOnce()
            MusicSource.Kind.PLAYLIST -> {
                val ids = playlists.getPlaylistsOnce().find { it.id == source.playlistId }?.songIds.orEmpty()
                val byId = music.getSongsByIds(ids).first().associateBy { it.id }
                ids.mapNotNull(byId::get)
            }
        }
        return if (source.shuffle) songs.shuffled() else songs
    }
}
