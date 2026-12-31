package com.theveloper.pixelplay.presentation.components.player.styles

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import coil.size.Size
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.presentation.components.scoped.rememberSmoothProgress
import kotlin.math.abs
import kotlinx.collections.immutable.ImmutableList
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** What a player style draws. Position is not here: it changes too often, see [StyleProgress]. */
@Immutable
internal data class StyledPlayerModel(
    val song: Song,
    val queue: ImmutableList<Song>,
    val queueIndex: Int,
    val isPlaying: Boolean,
    val isBuffering: Boolean,
    val isFavorite: Boolean,
    val isShuffleEnabled: Boolean,
    val isShuffleBusy: Boolean,
    val repeatMode: Int,
    val durationMs: Long,
    /** False while the sheet moves, is covered, or is only prewarming: nothing may loop then. */
    val isAnimating: Boolean,
    val artSize: Size,
    val isCasting: Boolean,
    val isCastConnecting: Boolean,
    val isBluetoothActive: Boolean,
    /** Null when the device cannot vibrate. */
    val isHapticsOn: Boolean?,
) {
    /** Idle motion (sway, breathing) runs only for music you can hear on a player you can see. */
    val isAlive: Boolean get() = isPlaying && isAnimating
}

@Immutable
internal data class StyledPlayerActions(
    val onPlayPause: () -> Unit,
    val onNext: () -> Unit,
    val onPrevious: () -> Unit,
    val onSeek: (Long) -> Unit,
    val onQueueItem: (Song, Int) -> Unit,
    val onCollapse: () -> Unit,
    val onQueue: () -> Unit,
    val onCast: () -> Unit,
    val onLyrics: () -> Unit,
    val onShuffle: () -> Unit,
    val onRepeat: () -> Unit,
    val onFavorite: () -> Unit,
    val onAlbum: () -> Unit,
    val onArtist: () -> Unit,
    val onShare: () -> Unit,
    val onSongOptions: () -> Unit,
    val onHaptics: () -> Unit,
    val onHapticsSheet: () -> Unit,
    val onPickStyle: () -> Unit,
)

/** PixelPlayer's own wavy seek bar in the style's colours: (active, text and track). */
internal typealias StyledSeekBar = @Composable (Color, Color) -> Unit

/** Playback position for styles that draw their own. Read [fraction] in draw lambdas only. */
@Stable
internal class StyleProgress(
    private val smooth: State<Float>,
    private val durationMs: () -> Long,
    private val onSeek: (Long) -> Unit,
) {
    private var scrub by mutableStateOf<Float?>(null)

    /** A seek takes a moment to land; hold its target so the playhead does not jump back. */
    private var held by mutableStateOf<Float?>(null)

    val fraction: Float get() = (scrub ?: held ?: smooth.value).coerceIn(0f, 1f)
    val positionMs: Long get() = (fraction * durationMs()).toLong()

    fun scrubTo(value: Float) {
        scrub = value.coerceIn(0f, 1f)
    }

    fun commit() {
        val target = scrub ?: return
        held = target
        scrub = null
        onSeek((target * durationMs()).toLong())
    }

    fun cancel() {
        scrub = null
    }

    fun seekTo(value: Float) {
        scrubTo(value)
        commit()
    }

    suspend fun releaseWhenCaughtUp() {
        snapshotFlow { held }.collect { target ->
            if (target == null) return@collect
            withTimeoutOrNull(5_000L) { snapshotFlow { smooth.value }.first { abs(it - target) < 0.02f } }
            if (held == target) held = null
        }
    }
}

@Composable
internal fun rememberStyleProgress(
    model: StyledPlayerModel,
    positionProvider: () -> Long,
    onSeek: (Long) -> Unit,
): StyleProgress {
    val playing by rememberUpdatedState(model.isPlaying)
    val duration by rememberUpdatedState(model.durationMs)
    val seek by rememberUpdatedState(onSeek)
    val (smooth, _) = rememberSmoothProgress(
        isPlayingProvider = { playing },
        currentPositionProvider = positionProvider,
        totalDuration = model.durationMs,
        isVisible = model.isAnimating,
    )
    val progress = remember(model.song.id, smooth) { StyleProgress(smooth, { duration }, { seek(it) }) }
    LaunchedEffect(progress) { progress.releaseWhenCaughtUp() }
    return progress
}

/** Drag or tap anywhere on the element to seek along its width; one seek, on release. */
internal fun Modifier.scrubbable(progress: StyleProgress, label: String): Modifier = this
    .semantics {
        contentDescription = label
        progressBarRangeInfo = ProgressBarRangeInfo(progress.fraction, 0f..1f)
        setProgress { target ->
            progress.seekTo(target)
            true
        }
    }
    .pointerInput(progress) {
        awaitEachGesture {
            val down = awaitFirstDown()
            fun at(x: Float) = x / size.width.coerceAtLeast(1)
            val start = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
            if (start != null) {
                progress.scrubTo(at(start.position.x))
                val finished = horizontalDrag(start.id) { change ->
                    change.consume()
                    progress.scrubTo(at(change.position.x))
                }
                if (finished) progress.commit() else progress.cancel()
            } else {
                currentEvent.changes.firstOrNull { it.id == down.id && it.changedToUp() }?.let {
                    it.consume()
                    progress.seekTo(at(it.position.x))
                }
            }
        }
    }
