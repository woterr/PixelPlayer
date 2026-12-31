package com.theveloper.pixelplay.dock

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.model.Lyrics
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.ui.effects.pressBounce
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow

/** The chosen design. A tap brings the buttons, a swipe to the side the next design. */
@Composable
internal fun DockScreen(
    song: StateFlow<Song?>,
    lyrics: StateFlow<Lyrics?>,
    isPlaying: StateFlow<Boolean>,
    position: StateFlow<Long>,
    design: DockDesign,
    onDesign: (DockDesign) -> Unit,
    onPrevious: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onExit: () -> Unit,
) {
    val current by song.collectAsStateWithLifecycle()
    val words by lyrics.collectAsStateWithLifecycle()
    val playing by isPlaying.collectAsStateWithLifecycle()
    var minute by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000L - System.currentTimeMillis() % 60_000L)
            minute++
        }
    }
    // The picture wanders a little every minute, so nothing burns into an OLED screen.
    val (x, y) = DRIFT[minute % DRIFT.size]
    val driftX by animateDpAsState(x.dp, tween(4_000), label = "driftX")
    val driftY by animateDpAsState(y.dp, tween(4_000), label = "driftY")

    val cover = rememberDockCover(current?.albumArtUriString)
    val smooth = rememberSmoothPosition(position, playing)
    val length by rememberUpdatedState(current?.duration ?: 0L)
    val state = DockState(
        songId = current?.id,
        title = current?.title.orEmpty(),
        artist = current?.displayArtist.orEmpty(),
        lines = words?.synced.orEmpty(),
        playing = playing,
        minute = minute,
        cover = cover,
        colors = cover.colors.animated(),
        position = smooth,
        progress = remember { { if (length > 0) smooth().toFloat() / length else 0f } },
        positions = position,
    )

    var taps by remember { mutableIntStateOf(0) }
    LaunchedEffect(taps) {
        if (taps > 0) {
            delay(CONTROLS_MS)
            taps = 0
        }
    }
    val shownDesign by rememberUpdatedState(design)
    val pick by rememberUpdatedState(onDesign)
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(Unit) {
                var moved = 0f
                detectHorizontalDragGestures(
                    onDragStart = { moved = 0f },
                    onDragEnd = {
                        if (moved < -SWIPE_DP.dp.toPx()) pick(shownDesign.step(1))
                        if (moved > SWIPE_DP.dp.toPx()) pick(shownDesign.step(-1))
                    },
                ) { change, amount ->
                    change.consume()
                    moved += amount
                }
            }
            .clickable(remember { MutableInteractionSource() }, indication = null) { taps = if (taps == 0) 1 else 0 }
    ) {
        AnimatedContent(
            // Without a song only the clock has something to show.
            targetState = if (current == null) DockDesign.NIGHT else design,
            transitionSpec = {
                val forward = (targetState.ordinal - initialState.ordinal).mod(DockDesign.entries.size) == 1
                val side = if (forward) 1 else -1
                (slideInHorizontally(spring(0.9f, Spring.StiffnessLow)) { it / 3 * side } + fadeIn(tween(420))) togetherWith
                    (slideOutHorizontally(spring(0.9f, Spring.StiffnessLow)) { -it / 3 * side } + fadeOut(tween(320)))
            },
            label = "dockDesign",
        ) { shown ->
            // A bit larger than the screen, so its edges stay outside while it wanders.
            Box(Modifier.fillMaxSize().graphicsLayer { scaleX = 1.03f; scaleY = 1.03f }.offset(driftX, driftY)) {
                DockDesignContent(shown, state)
            }
        }
        AnimatedVisibility(
            taps > 0,
            Modifier.align(Alignment.BottomCenter),
            enter = fadeIn(tween(250)) + slideInVertically(spring(0.85f, Spring.StiffnessMediumLow)) { it / 3 },
            exit = fadeOut(tween(350)) + slideOutVertically(tween(350)) { it / 4 },
        ) {
            Controls(
                design = design,
                playing = playing,
                onPrevious = { taps++; onPrevious() },
                onPlayPause = { taps++; onPlayPause() },
                onNext = { taps++; onNext() },
                onExit = onExit,
            )
        }
    }
}

@Composable
private fun Controls(
    design: DockDesign,
    playing: Boolean,
    onPrevious: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onExit: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.82f))))
            .padding(top = 88.dp, bottom = 52.dp, start = 24.dp, end = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(30.dp)) {
            Glyph(Icons.Rounded.SkipPrevious, R.string.dock_previous, 40.dp, onPrevious)
            Glyph(
                if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                if (playing) R.string.dock_pause else R.string.common_play, 60.dp, onPlayPause,
            )
            Glyph(Icons.Rounded.SkipNext, R.string.dock_next, 40.dp, onNext)
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                DockDesign.entries.forEach {
                    val width by animateDpAsState(if (it == design) 20.dp else 6.dp, spring(0.7f, Spring.StiffnessMediumLow), label = "dot")
                    Box(
                        Modifier.padding(end = 6.dp).width(width).size(width, 6.dp)
                            .background(Color.White.copy(alpha = if (it == design) 1f else 0.35f), CircleShape)
                    )
                }
                BasicText(
                    stringResource(design.title),
                    Modifier.padding(start = 8.dp),
                    style = TextStyle(Color.White, 15.sp, fontFamily = DockWide),
                )
            }
            Glyph(Icons.Rounded.Close, R.string.dock_close, 26.dp, onExit)
        }
    }
}

@Composable
private fun Glyph(icon: ImageVector, label: Int, size: Dp, onClick: () -> Unit) {
    Icon(
        icon,
        stringResource(label),
        tint = Color.White,
        modifier = Modifier
            .pressBounce(depth = 0.14f)
            .clip(CircleShape)
            .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onClick)
            .padding(8.dp)
            .size(size),
    )
}

private const val CONTROLS_MS = 4_500L
private const val SWIPE_DP = 60
private val DRIFT = listOf(0 to 0, 5 to -3, 2 to 4, -5 to 3, -2 to -4, 4 to 4, -4 to -2)
