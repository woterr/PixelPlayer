package com.theveloper.pixelplay.presentation.components.player.styles

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.graphics.shapes.Morph
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.utils.formatDuration
import kotlin.math.atan2

private const val TICKS = 60

/** A tuning dial: turn the ring of sixty ticks past the needle to seek, one full turn per song. */
@Composable
internal fun DialPlayer(model: StyledPlayerModel, actions: StyledPlayerActions, progress: StyleProgress) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxSize().background(scheme.surface).navigationBarsPadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        StyleTopBar(model, actions, scheme.secondaryContainer, scheme.onSecondaryContainer, scheme.primary, scheme.onPrimary) {
            // The row below is full.
            ShareButton(actions, scheme.secondaryContainer, scheme.onSecondaryContainer, 44.dp)
        }
        Dial(model, actions, progress, Modifier.weight(1f).fillMaxWidth())
        val mono = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.Monospace, letterSpacing = 0.12.em)
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            ElapsedText(progress, scheme.onSurface, mono)
            Text("/", style = mono, color = scheme.onSurfaceVariant)
            Text(formatDuration(model.durationMs), style = mono, color = scheme.onSurfaceVariant)
        }
        Column(Modifier.padding(horizontal = 24.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            StyleTitleText(
                model.song.title, MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                scheme.onSurface, actions.onAlbum, maxLines = 2, textAlign = TextAlign.Center,
            )
            StyleTitleText(model.song.displayArtist, MaterialTheme.typography.bodyLarge, scheme.onSurfaceVariant, actions.onArtist, textAlign = TextAlign.Center)
        }
        val toggles = ToggleColors(Color.Transparent, scheme.primary, scheme.primary, scheme.onPrimary)
        Row(
            Modifier.padding(top = 8.dp, bottom = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StyleIconButton(actions.onPrevious, Icons.Rounded.SkipPrevious, stringResource(R.string.player_action_previous), scheme.secondaryContainer, scheme.onSecondaryContainer, size = 60.dp, iconSize = 30.dp)
            LikeToggle(model, actions, toggles)
            ShuffleToggle(model, actions, toggles)
            RepeatToggle(model, actions, toggles)
            LyricsButton(actions, toggles)
            StyleIconButton(actions.onNext, Icons.Rounded.SkipNext, stringResource(R.string.player_action_next), scheme.secondaryContainer, scheme.onSecondaryContainer, size = 60.dp, iconSize = 30.dp)
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Dial(model: StyledPlayerModel, actions: StyledPlayerActions, progress: StyleProgress, modifier: Modifier) {
    val scheme = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    val cuts = remember {
        listOf(
            MaterialShapes.Sunny, MaterialShapes.Cookie9Sided, MaterialShapes.Clover4Leaf,
            MaterialShapes.Cookie12Sided, MaterialShapes.SoftBurst,
        )
    }
    val puck = remember(model.song.id) { Morph(MaterialShapes.Circle, cuts[model.song.id.hashCode().mod(cuts.size)]) }
    val bloom = animateFloatAsState(
        if (model.isPlaying) 1f else 0f,
        spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessLow),
        label = "dialPuck",
    )
    val swipe = rememberSwipeSkipState()
    val label = stringResource(R.string.player_action_seek)

    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val dial = (minOf(maxWidth, maxHeight) * 0.92f).coerceAtLeast(1.dp)
        Canvas(
            Modifier
                .size(dial)
                .semantics {
                    contentDescription = label
                    progressBarRangeInfo = ProgressBarRangeInfo(progress.fraction, 0f..1f)
                    setProgress { progress.seekTo(it); true }
                }
                .pointerInput(progress) {
                    // The ring turns in every direction, so it claims the touch at once;
                    // otherwise a downward turn would also start closing the player.
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val radius = (down.position - center).getDistance() / (minOf(size.width, size.height) / 2f)
                        if (radius !in 0.62f..1.06f) return@awaitEachGesture
                        down.consume()
                        fun angle(p: Offset) = Math.toDegrees(atan2(p.y - center.y, p.x - center.x).toDouble()).toFloat()
                        var last = angle(down.position)
                        var value = progress.fraction
                        var detent = (value * TICKS).toInt()
                        var turned = false
                        val released = drag(down.id) { change ->
                            change.consume()
                            val now = angle(change.position)
                            var delta = now - last
                            if (delta > 180f) delta -= 360f
                            if (delta < -180f) delta += 360f
                            last = now
                            value = (value + delta / 360f).coerceIn(0f, 1f)
                            turned = true
                            progress.scrubTo(value)
                            val tick = (value * TICKS).toInt()
                            if (tick != detent) {
                                detent = tick
                                haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                            }
                        }
                        if (turned && released) progress.commit() else progress.cancel()
                    }
                },
        ) {
            val fraction = progress.fraction
            val outer = size.minDimension / 2f - 8.dp.toPx()
            val inner = outer * 0.88f
            val filled = (fraction * TICKS).toInt()
            rotate(-fraction * 360f) {
                for (i in 0 until TICKS) {
                    val on = i < filled
                    rotate(i * 360f / TICKS) {
                        drawLine(
                            if (on) scheme.primary else scheme.outlineVariant,
                            Offset(center.x, center.y - inner), Offset(center.x, center.y - outer),
                            strokeWidth = (if (on) 6.dp else 4.dp).toPx(), cap = StrokeCap.Round,
                        )
                    }
                }
            }
            drawLine(
                scheme.onSurface,
                Offset(center.x, center.y - outer - 5.dp.toPx()), Offset(center.x, center.y - inner + 6.dp.toPx()),
                strokeWidth = 7.dp.toPx(), cap = StrokeCap.Round,
            )
        }
        Box(
            Modifier
                .size(dial * 0.50f)
                .graphicsLayer { translationX = swipe.offset.value * 0.4f }
                .morphClip({ puck }, { bloom.value })
                .swipeToSkip(swipe, actions)
                .coverTaps(actions, stringResource(R.string.player_action_play)),
        ) {
            StyleArtwork(model.song, model, Modifier.fillMaxSize())
            CoverStatus(model, 56.dp)
        }
    }
}
