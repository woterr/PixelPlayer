package com.theveloper.pixelplay.glance

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.os.PowerManager
import android.view.Display
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import coil.imageLoader
import coil.request.ImageRequest
import com.google.common.util.concurrent.ListenableFuture
import com.theveloper.pixelplay.data.media.MediaMapper
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.preferences.ThemePreferencesRepository
import com.theveloper.pixelplay.data.service.MusicService
import com.theveloper.pixelplay.data.service.PlaybackActivityTracker
import com.theveloper.pixelplay.presentation.viewmodel.ColorSchemeProcessor
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import timber.log.Timber

/**
 * Shows the playing song on the always-on display.
 *
 * Only a window of an accessibility service may be there. That is all the service is for: it asks
 * for no events and cannot read the screen, see res/xml/glance_service.xml.
 */
@AndroidEntryPoint
class GlanceService : AccessibilityService(), Player.Listener {
    @Inject lateinit var preferences: GlancePreferences
    @Inject lateinit var themePreferences: ThemePreferencesRepository
    @Inject lateinit var mediaMapper: MediaMapper
    @Inject lateinit var colorSchemes: ColorSchemeProcessor

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val screenOff = MutableStateFlow(false)
    private var options = GlanceOptions()
    private var view: GlanceView? = null
    private var connection: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private var shownSong: String? = null
    private var coverJob: Job? = null

    private val power by lazy { getSystemService(PowerManager::class.java) }
    private val displays by lazy { getSystemService(DisplayManager::class.java) }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = checkScreen()
    }

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit
        override fun onDisplayChanged(displayId: Int) {
            if (displayId == Display.DEFAULT_DISPLAY) checkScreen()
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        _isOn.value = true
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
        }
        ContextCompat.registerReceiver(this, screenReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        displays.registerDisplayListener(displayListener, null)
        scope.launch {
            preferences.options.collect {
                options = it
                view?.options = it
            }
        }
        scope.launch {
            combine(screenOff, PlaybackActivityTracker.playing, ::Pair).collectLatest { (off, playing) ->
                when {
                    // Gone at once: the lock screen is already showing.
                    !off -> remove()
                    playing -> {
                        // Let the system finish its own fade to the always-on display.
                        if (view == null) delay(APPEAR_DELAY_MS)
                        show()
                    }
                    // Songs that load are a short pause too.
                    view != null -> {
                        delay(PAUSE_GRACE_MS)
                        view?.hide(::remove)
                    }
                }
            }
        }
        checkScreen()
    }

    private fun checkScreen() {
        view?.isCalm = power.isPowerSaveMode
        view?.setDrawing(isPanelLit())
        screenOff.value = !power.isInteractive
    }

    private fun isPanelLit() = displays.getDisplay(Display.DEFAULT_DISPLAY)?.state != Display.STATE_OFF

    private fun show() {
        view?.let {
            it.cancelHide()
            return
        }
        val glance = GlanceView(this).also {
            it.options = options
            it.isCalm = power.isPowerSaveMode
            it.progress = ::songProgress
        }
        val window = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            title = "PixelPlayer glance"
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }
        try {
            getSystemService(WindowManager::class.java).addView(glance, window)
        } catch (e: RuntimeException) {
            Timber.w(e, "The always-on display took no window")
            return
        }
        view = glance
        glance.setDrawing(isPanelLit())
        connect()
    }

    private fun remove() {
        view?.let { glance ->
            runCatching { getSystemService(WindowManager::class.java).removeViewImmediate(glance) }
        }
        view = null
        shownSong = null
        coverJob?.cancel()
        controller?.removeListener(this)
        controller = null
        connection?.let(MediaController::releaseFuture)
        connection = null
    }

    private fun connect() {
        val future = MediaController.Builder(this, SessionToken(this, ComponentName(this, MusicService::class.java)))
            .buildAsync()
        connection = future
        future.addListener({
            if (connection !== future) return@addListener
            controller = runCatching { future.get() }.getOrNull()?.also {
                it.addListener(this)
                show(it.currentMediaItem)
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun songProgress(): Float {
        val player = controller ?: return 0f
        val length = player.duration
        return if (length > 0) player.currentPosition.toFloat() / length else 0f
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = show(mediaItem)

    private fun show(item: MediaItem?) {
        val glance = view ?: return
        val song = item?.let(mediaMapper::resolveSongFromMediaItem) ?: return
        if (song.id == shownSong) return
        shownSong = song.id
        glance.showSong(song.id, song.title, song.displayArtist)
        coverJob?.cancel()
        coverJob = scope.launch {
            launch { glance.showArt(cover(song)) }
            launch { accent(song)?.let(glance::showAccent) }
        }
    }

    private suspend fun cover(song: Song) = imageLoader.execute(
        ImageRequest.Builder(this)
            .data(song.albumArtUriString)
            .size(COVER_PX)
            .allowHardware(false)
            .build()
    ).drawable?.toBitmap()

    private suspend fun accent(song: Song): Int? = song.albumArtUriString?.let { uri ->
        colorSchemes.getOrGenerateColorScheme(
            albumArtUri = uri,
            paletteStyle = themePreferences.albumArtPaletteStyleFlow.first(),
            colorAccuracyLevel = themePreferences.albumArtColorAccuracyFlow.first(),
        )?.dark?.primary?.toArgb()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        _isOn.value = false
        runCatching { unregisterReceiver(screenReceiver) }
        displays.unregisterDisplayListener(displayListener)
        remove()
        scope.cancel()
        return super.onUnbind(intent)
    }

    companion object {
        private const val APPEAR_DELAY_MS = 900L
        private const val PAUSE_GRACE_MS = 4_000L
        private const val COVER_PX = 640

        private var instance: GlanceService? = null
        private val _isOn = MutableStateFlow(false)

        /** Whether it is allowed in Android's accessibility settings. */
        val isOn: StateFlow<Boolean> = _isOn.asStateFlow()

        /** Takes the permission back. Only the user can give it again. */
        fun turnOff() {
            instance?.disableSelf()
        }
    }
}
