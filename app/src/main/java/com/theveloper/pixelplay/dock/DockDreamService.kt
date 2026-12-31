package com.theveloper.pixelplay.dock

import android.content.ComponentName
import android.service.dreams.DreamService
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import com.theveloper.pixelplay.data.media.MediaMapper
import com.theveloper.pixelplay.data.model.Lyrics
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.repository.LyricsRepository
import com.theveloper.pixelplay.data.service.MusicService
import com.theveloper.pixelplay.ui.theme.PixelPlayTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import timber.log.Timber

/** Screensaver for a phone on a stand or a docked tablet, in one of the [DockDesign]s. */
@AndroidEntryPoint
class DockDreamService : DreamService(), LifecycleOwner, SavedStateRegistryOwner, Player.Listener {
    @Inject lateinit var mediaMapper: MediaMapper
    @Inject lateinit var lyricsRepository: LyricsRepository
    @Inject lateinit var preferences: DockPreferences

    // A dream is a service with a window, so it brings its own lifecycle for Compose.
    private val registry = LifecycleRegistry(this)
    private val savedState = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = registry
    override val savedStateRegistry: SavedStateRegistry get() = savedState.savedStateRegistry

    private val song = MutableStateFlow<Song?>(null)
    private val lyrics = MutableStateFlow<Lyrics?>(null)
    private val isPlaying = MutableStateFlow(false)
    private val position = MutableStateFlow(0L)
    private var connection: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private var lyricsJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        savedState.performRestore(null)
        registry.currentState = Lifecycle.State.CREATED
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        isInteractive = true
        isFullscreen = true
        isScreenBright = false
        window.decorView.apply {
            setViewTreeLifecycleOwner(this@DockDreamService)
            setViewTreeSavedStateRegistryOwner(this@DockDreamService)
        }
        setContentView(
            ComposeView(this).apply {
                setContent {
                    PixelPlayTheme(darkTheme = true) {
                        // Null until it is read: starting with another design would flash it.
                        val design by preferences.design.collectAsStateWithLifecycle(null)
                        DockScreen(
                            song = song,
                            lyrics = lyrics,
                            isPlaying = isPlaying,
                            position = position,
                            design = design ?: return@PixelPlayTheme,
                            onDesign = { lifecycleScope.launch { preferences.save(it) } },
                            onPrevious = { controller?.seekToPrevious() },
                            onPlayPause = { controller?.let { if (it.isPlaying) it.pause() else it.play() } },
                            onNext = { controller?.seekToNext() },
                            onExit = ::finish,
                        )
                    }
                }
            }
        )
    }

    override fun onDreamingStarted() {
        super.onDreamingStarted()
        registry.currentState = Lifecycle.State.RESUMED
        val future = MediaController.Builder(this, SessionToken(this, ComponentName(this, MusicService::class.java)))
            .buildAsync()
        connection = future
        future.addListener({
            controller = runCatching { future.get() }.getOrNull()?.also {
                it.addListener(this)
                onIsPlayingChanged(it.isPlaying)
                show(it.currentMediaItem)
            }
        }, MoreExecutors.directExecutor())
        lifecycleScope.launch {
            while (true) {
                controller?.let { position.value = it.currentPosition }
                delay(POSITION_INTERVAL_MS)
            }
        }
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = show(mediaItem)

    override fun onIsPlayingChanged(playing: Boolean) {
        isPlaying.value = playing
        // Dim when nothing plays, as it may be on a bedside table.
        isScreenBright = playing
    }

    private fun show(item: MediaItem?) {
        val next = item?.let(mediaMapper::resolveSongFromMediaItem)
        if (next?.id == song.value?.id) return
        song.value = next
        lyrics.value = null
        position.value = 0L
        lyricsJob?.cancel()
        if (next == null) return
        lyricsJob = lifecycleScope.launch {
            lyrics.value = try {
                lyricsRepository.getLyrics(next)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "No lyrics for dock mode")
                null
            }
        }
    }

    override fun onDreamingStopped() {
        controller?.removeListener(this)
        controller = null
        connection?.let(MediaController::releaseFuture)
        connection = null
        registry.currentState = Lifecycle.State.CREATED
        super.onDreamingStopped()
    }

    override fun onDestroy() {
        registry.currentState = Lifecycle.State.DESTROYED
        super.onDestroy()
    }

    private companion object {
        const val POSITION_INTERVAL_MS = 250L
    }
}
