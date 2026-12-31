package com.theveloper.pixelplay.presentation.components.player.styles

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import com.theveloper.pixelplay.ui.theme.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.theveloper.pixelplay.R
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/** The queue as a fan of covers to swipe through, over a floating toolbar. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun GesturePlayer(model: StyledPlayerModel, actions: StyledPlayerActions, seekBar: StyledSeekBar) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxSize().background(scheme.surface).navigationBarsPadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 20.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StyleIconButton(
                actions.onCollapse, painterResource(R.drawable.rounded_keyboard_arrow_down_24),
                stringResource(R.string.player_cd_collapse),
                container = scheme.secondaryContainer, content = scheme.onSecondaryContainer, iconSize = 26.dp,
            )
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                FilledTonalButton(
                    onClick = actions.onLyrics,
                    shapes = ButtonDefaults.shapes(),
                    contentPadding = PaddingValues(horizontal = 14.dp),
                    modifier = Modifier.height(44.dp),
                ) {
                    Icon(Icons.Rounded.Lyrics, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.player_action_lyrics), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HapticsButton(model, actions, scheme.secondaryContainer, scheme.onSecondaryContainer, scheme.primary, scheme.onPrimary)
                SongOptionsButton(actions, scheme.secondaryContainer, scheme.onSecondaryContainer)
                QueueButton(actions, scheme.secondaryContainer, scheme.onSecondaryContainer)
            }
        }
        if (model.song.album.isNotBlank()) {
            Text(stringResource(R.string.player_playing_from), style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
            StyleTitleText(
                model.song.album,
                MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                scheme.onSurface,
                actions.onAlbum,
                Modifier.padding(horizontal = 32.dp),
            )
        }
        CoverFan(model, actions, Modifier.weight(1f).fillMaxWidth())
        Column(Modifier.padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            StyleTitleText(
                model.song.title, MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                scheme.onSurface, actions.onAlbum, textAlign = TextAlign.Center,
            )
            StyleTitleText(
                model.song.displayArtist, MaterialTheme.typography.titleMedium,
                scheme.onSurfaceVariant, actions.onArtist, textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(12.dp))
            seekBar(scheme.primary, scheme.onSurface)
        }
        val toggles = ToggleColors(Color.Transparent, scheme.onSecondaryContainer, scheme.primary, scheme.onPrimary)
        HorizontalFloatingToolbar(
            expanded = true,
            floatingActionButton = {
                LikeToggle(
                    model, actions,
                    ToggleColors(scheme.primaryContainer, scheme.onPrimaryContainer, scheme.primary, scheme.onPrimary),
                    Modifier.size(60.dp),
                )
            },
            colors = FloatingToolbarDefaults.standardFloatingToolbarColors(
                toolbarContainerColor = scheme.secondaryContainer,
                toolbarContentColor = scheme.onSecondaryContainer,
            ),
            modifier = Modifier.padding(top = 12.dp, bottom = 16.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                ShuffleToggle(model, actions, toggles)
                RepeatToggle(model, actions, toggles)
                ShareButton(actions, Color.Transparent, scheme.onSecondaryContainer)
                CastButton(model, actions, Color.Transparent, scheme.onSecondaryContainer, scheme.primary, scheme.onPrimary, 48.dp)
            }
        }
    }
}

/**
 * At most five covers are composed. Where each one sits is worked out in its layer block,
 * so a swipe moves layers and composes only when a new cover comes into range.
 */
@Composable
private fun CoverFan(model: StyledPlayerModel, actions: StyledPlayerActions, modifier: Modifier) {
    val queue = model.queue
    val index = model.queueIndex.coerceAtLeast(0)
    val position = remember { Animatable(index.toFloat()) }
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val latestQueue by rememberUpdatedState(queue)
    val latestIndex by rememberUpdatedState(index)
    val latestActions by rememberUpdatedState(actions)

    LaunchedEffect(index, queue.size) {
        // A reshuffle can move the song far away; there is nothing meaningful to scroll past then.
        if (abs(position.value - index) > 3f) position.snapTo(index.toFloat())
        else position.animateTo(index.toFloat(), spring(0.78f, Spring.StiffnessMediumLow))
    }
    val center by remember { derivedStateOf { position.value.roundToInt() } }

    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val coverSize = minOf(maxWidth * 0.86f, maxHeight * 0.92f).coerceAtLeast(1.dp)
        val spacingPx = with(LocalDensity.current) { (coverSize * 0.75f).toPx() }
        val corner = RoundedCornerShape(coverSize * 0.08f)
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(spacingPx) {
                    var travelled = 0f
                    val start = mutableIntStateOf(0)
                    fun settle(target: Int) = scope.launch {
                        position.animateTo(target.toFloat(), spring(0.78f, Spring.StiffnessMediumLow))
                    }
                    detectHorizontalDragGestures(
                        onDragStart = { travelled = 0f; start.intValue = latestIndex },
                        onHorizontalDrag = { change, amount ->
                            change.consume()
                            travelled -= amount / spacingPx
                            val target = (start.intValue + travelled).coerceIn(-0.25f, latestQueue.lastIndex.coerceAtLeast(0) + 0.25f)
                            scope.launch { position.snapTo(target) }
                        },
                        onDragEnd = {
                            // A third of a cover is enough to mean it; Koda asks for half.
                            val from = start.intValue
                            val nearest = when {
                                travelled > 0.33f -> maxOf(from + 1, (from + travelled).roundToInt())
                                travelled < -0.33f -> minOf(from - 1, (from + travelled).roundToInt())
                                else -> from
                            }.coerceIn(0, latestQueue.lastIndex.coerceAtLeast(0))
                            settle(nearest)
                            if (nearest != from) {
                                haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                                latestActions.onQueueItem(latestQueue[nearest], nearest)
                            }
                        },
                        onDragCancel = { settle(latestIndex) },
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            val shown = if (queue.isEmpty()) 0..0 else (center - 2).coerceAtLeast(0)..(center + 2).coerceAtMost(queue.lastIndex)
            for (i in shown) {
                key(i) {
                    val song = if (i == index) model.song else queue[i]
                    val isCenter = i == center
                    Box(
                        Modifier
                            .zIndex(10f - abs(i - center))
                            .size(coverSize)
                            .graphicsLayer {
                                val relative = i - position.value
                                val distance = abs(relative)
                                val scale = (1f - distance * 0.30f).coerceIn(0.55f, 1f)
                                translationX = relative * spacingPx
                                translationY = 10.dp.toPx() * distance
                                rotationZ = relative * 8f
                                scaleX = scale
                                scaleY = scale
                                alpha = (1f - distance * 0.45f).coerceIn(0.35f, 1f)
                                shadowElevation = 14.dp.toPx() * (1f - distance).coerceAtLeast(0.2f)
                                shape = corner
                                clip = true
                            }
                            .then(
                                if (isCenter) Modifier.coverTaps(actions, stringResource(R.string.player_action_play)) else Modifier
                            ),
                    ) {
                        StyleArtwork(song, model, Modifier.fillMaxSize())
                        if (i == index) CoverStatus(model, 72.dp)
                    }
                }
            }
        }
    }
}
