package com.theveloper.pixelplay.data.playback

import android.content.Context
import android.net.ConnectivityManager
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheWriter
import com.theveloper.pixelplay.data.jam.JamSessionManager
import com.theveloper.pixelplay.data.media.MediaMapper
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.playback.haptics.BeatHaptics
import com.theveloper.pixelplay.data.repository.MusicRepository
import com.theveloper.pixelplay.data.service.player.DualPlayerEngine
import com.theveloper.pixelplay.data.youtube.YouTubeArtistRepair
import com.theveloper.pixelplay.data.youtube.YouTubeRepository
import com.theveloper.pixelplay.data.youtube.YtSongUri
import com.theveloper.pixelplay.utils.MediaItemBuilder
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectIndexed
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

/**
 * What happens around a playing song on this device: autoplay, loading ahead, SponsorBlock,
 * speed and haptics. Owned by the music service, whose main-thread scope runs all of it.
 */
@OptIn(UnstableApi::class)
class PlaybackExtrasController @Inject constructor(
    @ApplicationContext private val context: Context,
    private val preferences: PlaybackExtrasPreferences,
    private val engine: DualPlayerEngine,
    private val streamCache: StreamCache,
    private val radio: AutoplayRadio,
    private val sponsorBlock: SponsorBlock,
    private val musicRepository: MusicRepository,
    private val youTube: YouTubeRepository,
    private val jam: JamSessionManager,
    private val mediaMapper: MediaMapper,
    private val beatHaptics: BeatHaptics,
    private val artistRepair: YouTubeArtistRepair,
) {
    private lateinit var scope: CoroutineScope
    private var extras = PlaybackExtras()

    private var radioJob: Job? = null
    private var lastRadioSeed: String? = null
    private var preloadJob: Job? = null
    private var activeWriter: CacheWriter? = null
    private var sponsorJob: Job? = null
    private var retriedMediaId: String? = null

    fun start(scope: CoroutineScope) {
        this.scope = scope
        youTube.warmUpStreams()
        scope.launch(Dispatchers.IO) {
            try {
                artistRepair.run()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "Could not correct old artist names")
            }
        }
        scope.launch {
            preferences.extras.collect { next ->
                val previous = extras
                extras = next
                engine.setPlaybackExtras(next.speed, next.pitch, next.skipSilence)
                withContext(Dispatchers.IO) { streamCache.configure(next.streamCacheMb) }
                if (next.autoplayRadio && !previous.autoplayRadio) extendQueueIfEnding()
                if (next.sponsorBlock != previous.sponsorBlock) watchSponsorSegments()
            }
        }
        scope.launch {
            preferences.extras.map { it.musicHaptics to it.hapticStrength }.distinctUntilChanged()
                .collectIndexed { index, (on, strength) ->
                    engine.setBeatHaptics(on, strength)
                    // Not when the app starts, only when it was changed.
                    if (on && index > 0) beatHaptics.preview()
                }
        }
    }

    fun onTrackChanged() {
        retriedMediaId = null
        extendQueueIfEnding()
        prepareNext()
        preloadNext()
        watchSponsorSegments()
    }

    /** The user edited the queue, turned repeat off, or playback reached its end. */
    fun onQueueChanged() {
        extendQueueIfEnding()
        prepareNext()
    }

    fun release() {
        activeWriter?.cancel()
        engine.setBeatHaptics(false, 0f)
    }

    // --- Autoplay -------------------------------------------------------------------------

    private fun extendQueueIfEnding() {
        if (!extras.autoplayRadio || !::scope.isInitialized || radioJob?.isActive == true) return
        // In a Jam the shared queue decides what comes next.
        if (jam.session.value != null) return
        val player = engine.masterPlayer
        if (player.repeatMode != Player.REPEAT_MODE_OFF || engine.isTransitionRunning()) return
        val queue = engine.getFullQueue()
        if (queue.isEmpty() || queue.size - engine.getCurrentAbsoluteIndex() > REMAINING_BEFORE_RADIO) return
        val seedItem = queue.last()
        if (seedItem.mediaId == lastRadioSeed) return

        radioJob = scope.launch {
            val seed = songOf(seedItem) ?: return@launch
            val songs = try {
                radio.next(seed, queue.mapTo(HashSet()) { it.mediaId })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.tag(TAG).w(e, "Autoplay could not load similar songs")
                return@launch // The same seed is tried again on the next queue event.
            }
            if (songs.isEmpty()) return@launch
            while (engine.isTransitionRunning()) delay(300)
            // The queue may have been replaced or extended while the radio was loading.
            if (engine.getFullQueue().lastOrNull()?.mediaId != seedItem.mediaId || !extras.autoplayRadio) return@launch
            lastRadioSeed = seedItem.mediaId
            val master = engine.masterPlayer
            val hadEnded = master.playbackState == Player.STATE_ENDED
            master.addMediaItems(songs.map(MediaItemBuilder::build))
            Timber.tag(TAG).i("Autoplay added %d songs", songs.size)
            if (hadEnded && master.playWhenReady) master.seekToNextMediaItem()
        }
    }

    private suspend fun songOf(item: MediaItem): Song? =
        musicRepository.getSong(item.mediaId).first() ?: mediaMapper.resolveSongFromMediaItem(item)

    // --- Loading ahead ----------------------------------------------------------------------

    /** Finds out where the next songs are right away, so skipping does not have to wait for it. */
    private fun prepareNext() {
        if (!::scope.isInitialized) return
        val player = engine.masterPlayer
        val timeline = player.currentTimeline
        var index = player.currentMediaItemIndex
        if (timeline.isEmpty) return
        val videoIds = buildList {
            repeat(PREPARED_SONGS) {
                index = timeline.getNextWindowIndex(index, player.repeatMode, player.shuffleModeEnabled)
                if (index == C.INDEX_UNSET) return@buildList
                val uri = player.getMediaItemAt(index).localConfiguration?.uri ?: return@repeat
                if (uri.scheme == "ytmusic") add(YtSongUri.videoId(uri.toString()))
            }
        }
        if (videoIds.isNotEmpty()) scope.launch(Dispatchers.IO) {
            videoIds.filter { streamCache.completeKey(it) == null }.forEach { youTube.prepareStream(it) }
        }
    }

    private fun preloadNext() {
        preloadJob?.cancel()
        activeWriter?.cancel()
        if (extras.streamCacheMb <= 0) return
        val player = engine.masterPlayer
        val next = player.nextMediaItemIndex.takeIf { it != C.INDEX_UNSET }?.let(player::getMediaItemAt)
        val uri = next?.localConfiguration?.uri?.takeIf { it.scheme == "ytmusic" } ?: return
        preloadJob = scope.launch {
            // The current song goes first; it also keeps quick skipping from piling up downloads.
            delay(PRELOAD_DELAY_MS)
            while (isActive && !currentIsBuffered()) delay(2_000)
            withContext(Dispatchers.IO) { preload(uri) }
        }
    }

    private fun currentIsBuffered(): Boolean {
        val player = engine.masterPlayer
        return player.totalBufferedDuration >= BUFFERED_ENOUGH_MS ||
            (player.duration > 0 && player.bufferedPosition >= player.duration - 1_000)
    }

    private fun preload(uri: Uri) {
        val videoId = YtSongUri.videoId(uri.toString())
        if (streamCache.completeKey(videoId) != null) return
        val spec = engine.resolveYouTubeDataSpec(DataSpec(uri))?.takeIf { it.key != null } ?: return
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val everything = extras.preloadFullyOnMobileData || !connectivity.isActiveNetworkMetered
        runCatching { streamCache.preload(spec, if (everything) null else METERED_PRELOAD_BYTES) { activeWriter = it } }
            .onFailure { Timber.tag(TAG).d("Preload stopped: %s", it.message) }
    }

    // --- SponsorBlock -----------------------------------------------------------------------

    private fun watchSponsorSegments() {
        sponsorJob?.cancel()
        if (!extras.sponsorBlock || !::scope.isInitialized) return
        val item = engine.masterPlayer.currentMediaItem ?: return
        val videoId = item.localConfiguration?.uri?.toString()?.takeIf { it.startsWith("ytmusic://") }
            ?.let(YtSongUri::videoId) ?: return
        sponsorJob = scope.launch {
            val segments = runCatching { sponsorBlock.segments(videoId) }.getOrDefault(emptyList())
            if (segments.isEmpty()) return@launch
            while (isActive) {
                delay(500)
                val player = engine.masterPlayer
                if (player.currentMediaItem?.mediaId != item.mediaId) return@launch
                if (!player.isPlaying || engine.isTransitionRunning()) continue
                SponsorBlock.skipTarget(segments, player.currentPosition, player.duration)?.let(player::seekTo)
            }
        }
    }

    // --- Recovery -----------------------------------------------------------------------------

    /** A signed stream URL can expire or be refused; one fresh URL usually fixes it. */
    fun recoverFrom(error: PlaybackException): Boolean {
        if (error.errorCode !in PlaybackException.ERROR_CODE_IO_UNSPECIFIED..PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE) return false
        val player = engine.masterPlayer
        val item = player.currentMediaItem ?: return false
        val uri = item.localConfiguration?.uri?.takeIf { it.scheme == "ytmusic" } ?: return false
        if (retriedMediaId == item.mediaId) return false
        retriedMediaId = item.mediaId
        scope.launch {
            withContext(Dispatchers.IO) { youTube.invalidateStream(YtSongUri.videoId(uri.toString())) }
            if (player === engine.masterPlayer && player.currentMediaItem?.mediaId == item.mediaId) player.prepare()
        }
        return true
    }

    companion object {
        private const val TAG = "PlaybackExtras"
        private const val REMAINING_BEFORE_RADIO = 2
        private const val PREPARED_SONGS = 2
        private const val PRELOAD_DELAY_MS = 4_000L
        private const val BUFFERED_ENOUGH_MS = 45_000L
        private const val METERED_PRELOAD_BYTES = 512L * 1024L
    }
}
