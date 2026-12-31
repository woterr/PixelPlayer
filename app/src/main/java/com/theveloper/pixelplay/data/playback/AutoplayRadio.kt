package com.theveloper.pixelplay.data.playback

import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.youtube.InnerTubeClient
import com.theveloper.pixelplay.data.youtube.SongLinkResolver
import com.theveloper.pixelplay.data.youtube.YouTubeRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Finds songs to go on with when the queue runs out. */
@Singleton
class AutoplayRadio @Inject constructor(
    private val innerTube: InnerTubeClient,
    private val youTube: YouTubeRepository,
    private val links: SongLinkResolver,
) {
    /**
     * Songs similar to [seed] that are not in [queuedIds]. A local file is first matched to
     * its YouTube counterpart; empty when there is none or YouTube cannot be reached.
     */
    suspend fun next(seed: Song, queuedIds: Set<String>, limit: Int = 20): List<Song> = withContext(Dispatchers.IO) {
        val videoId = seed.youTubeId ?: links.matchVideoId(seed) ?: return@withContext emptyList()
        val seedId = YouTubeRepository.songIdFor(videoId).toString()
        pickNew(innerTube.fetchRadio(videoId, limit = limit * 2).map(youTube::toSong), queuedIds + seedId, seed, limit)
    }

    internal companion object {
        /** The radio may answer with the seed under another video id, e.g. its music video. */
        fun pickNew(radio: List<Song>, queuedIds: Set<String>, seed: Song, limit: Int): List<Song> =
            radio.filterNot { song ->
                song.id in queuedIds ||
                    (song.title.equals(seed.title, ignoreCase = true) && song.artist.equals(seed.artist, ignoreCase = true))
            }.distinctBy { it.id }.take(limit)
    }
}
