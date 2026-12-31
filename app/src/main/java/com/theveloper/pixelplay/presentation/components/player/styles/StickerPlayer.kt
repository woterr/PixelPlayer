package com.theveloper.pixelplay.presentation.components.player.styles

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import com.theveloper.pixelplay.R
import kotlin.math.abs
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** The cover is a die-cut sticker on a split page. Peel it off to skip, double tap to like. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun StickerPlayer(model: StyledPlayerModel, actions: StyledPlayerActions, seekBar: StyledSeekBar) {
    val scheme = MaterialTheme.colorScheme
    Box(Modifier.fillMaxSize().background(scheme.surface)) {
        Box(Modifier.fillMaxWidth().fillMaxHeight(0.42f).background(scheme.primaryContainer))
        Column(Modifier.fillMaxSize().navigationBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            StyleTopBar(model, actions, scheme.surface, scheme.onSurface, scheme.primary, scheme.onPrimary) {
                // The row below is full.
                ShareButton(actions, scheme.surface, scheme.onSurface, 44.dp)
            }
            Sticker(model, actions, scheme.secondaryContainer, Modifier.weight(1f).fillMaxWidth().padding(horizontal = 36.dp, vertical = 12.dp))
            Column(Modifier.padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                StyleTitleText(
                    model.song.title, MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                    scheme.onSurface, actions.onAlbum, maxLines = 2, textAlign = TextAlign.Center,
                )
                StyleTitleText(
                    model.song.displayArtist.uppercase(), MaterialTheme.typography.labelLarge.copy(letterSpacing = 0.12.em),
                    scheme.onSurfaceVariant, actions.onArtist, textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(12.dp))
                seekBar(scheme.primary, scheme.onSurface)
            }
            val toggles = ToggleColors(Color.Transparent, scheme.onSurfaceVariant, scheme.primary, scheme.onPrimary)
            Row(
                Modifier.padding(top = 12.dp, bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StyleIconButton(actions.onPrevious, Icons.Rounded.SkipPrevious, stringResource(R.string.player_action_previous), scheme.secondaryContainer, scheme.onSecondaryContainer, size = 60.dp, iconSize = 30.dp)
                StyleIconButton(actions.onNext, Icons.Rounded.SkipNext, stringResource(R.string.player_action_next), scheme.secondaryContainer, scheme.onSecondaryContainer, size = 60.dp, iconSize = 30.dp)
                LikeToggle(model, actions, toggles)
                ShuffleToggle(model, actions, toggles)
                RepeatToggle(model, actions, toggles)
                LyricsButton(actions, toggles)
            }
        }
    }
}

/** Bounded: with one song in the queue, or at its end, there may be no change to wait for. */
private suspend fun awaitChange(from: String, current: () -> String) {
    withTimeoutOrNull(600) { snapshotFlow(current).first { it != from } }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Sticker(model: StyledPlayerModel, actions: StyledPlayerActions, ring: Color, modifier: Modifier) {
    val cuts = remember {
        listOf(
            MaterialShapes.Clover4Leaf, MaterialShapes.Sunny, MaterialShapes.Cookie9Sided,
            MaterialShapes.Flower, MaterialShapes.Gem, MaterialShapes.Puffy,
        )
    }
    val cut = rememberDieCut(model.song.id, cuts)
    val offset = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    val slap = remember { Animatable(1f) }
    val sway = rememberIdleMotion(model.isAlive, from = -3f, to = 3f, rest = 0f, halfPeriodMs = 2_200)
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val latest by rememberUpdatedState(actions)
    val songId by rememberUpdatedState(model.song.id)

    Box(modifier, contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .aspectRatio(1f)
                .graphicsLayer {
                    translationX = offset.value.x
                    translationY = offset.value.y
                    rotationZ = sway.value + offset.value.x / 40f
                    scaleX = slap.value
                    scaleY = slap.value
                }
                .pointerInput(Unit) {
                    val threshold = 110.dp.toPx()
                    // Only a sideways start is ours; up opens the queue and down closes the player.
                    awaitEachGesture {
                        // Wait for a touch before any early return: returning at once would loop forever.
                        val down = awaitFirstDown(requireUnconsumed = false)
                        if (offset.isRunning) return@awaitEachGesture
                        val start = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
                            ?: return@awaitEachGesture
                        var pull = Offset.Zero
                        val released = drag(start.id) { change ->
                            pull += change.positionChange()
                            change.consume()
                            val target = pull
                            scope.launch { offset.snapTo(target) }
                        }
                        scope.launch {
                            if (released && abs(pull.x) > threshold) {
                                haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                                val direction = if (pull.x < 0) -1f else 1f
                                offset.animateTo(Offset(direction * size.width * 1.6f, pull.y), tween(220))
                                val peeled = songId
                                if (direction < 0) latest.onNext() else latest.onPrevious()
                                // Slap down the new cover, not the old one again.
                                awaitChange(peeled) { songId }
                                slap.snapTo(1.3f)
                                offset.snapTo(Offset.Zero)
                                slap.animateTo(1f, spring(0.45f, Spring.StiffnessMediumLow))
                            } else {
                                offset.animateTo(Offset.Zero, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMediumLow))
                            }
                        }
                    }
                }
                .morphClip({ cut.morph }, { cut.progress.value })
                .background(ring)
                .combinedClickable(
                    interactionSource = null,
                    indication = null,
                    onClickLabel = stringResource(R.string.player_action_play),
                    onLongClickLabel = stringResource(R.string.player_action_change_style),
                    onLongClick = actions.onPickStyle,
                    onDoubleClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                        actions.onFavorite()
                    },
                    onClick = actions.onPlayPause,
                )
                .padding(7.dp),
        ) {
            Box(Modifier.fillMaxSize().morphClip({ cut.morph }, { cut.progress.value })) {
                StyleArtwork(model.song, model, Modifier.fillMaxSize())
                CoverStatus(model)
            }
        }
    }
}
