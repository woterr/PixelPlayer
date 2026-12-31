package com.theveloper.pixelplay.presentation.components.player.styles

import com.theveloper.pixelplay.presentation.components.LocalMaterialTheme
import com.theveloper.pixelplay.ui.effects.rememberLikeBurst
import com.theveloper.pixelplay.ui.effects.likeBurst
import com.theveloper.pixelplay.ui.effects.onLongPress
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import com.theveloper.pixelplay.ui.theme.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledIconToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.toPath
import androidx.media3.common.Player
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.presentation.components.OptimizedAlbumArt
import com.theveloper.pixelplay.utils.formatDuration
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// ── Artwork and shapes ──────────────────────────────────────────────────────

@Composable
internal fun StyleArtwork(song: Song, model: StyledPlayerModel, modifier: Modifier = Modifier) {
    OptimizedAlbumArt(
        // YouTube covers are requested at 544 px, too coarse for a cover as wide as the screen.
        uri = song.albumArtUriString?.takeIf { it.isNotBlank() }?.replace("=w544-h544", "=w1080-h1080")
            ?: R.drawable.ic_music_placeholder,
        title = song.title,
        modifier = modifier,
        targetSize = model.artSize,
    )
}

/** MaterialShapes polygons are normalized to a unit box, so scaling to size is all they need. */
private class MorphShape(private val morph: Morph, private val progress: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val path = morph.toPath(progress).asComposePath()
        path.transform(Matrix().apply { scale(size.width, size.height) })
        return Outline.Generic(path)
    }
}

/**
 * Clips to [morph]. The progress is read inside the layer block, so a running morph only
 * updates the layer: no recomposition and no layout per frame.
 */
internal fun Modifier.morphClip(morph: () -> Morph, progress: () -> Float): Modifier = graphicsLayer {
    clip = true
    shape = MorphShape(morph(), progress())
}

/** A cut picked per track that morphs into the next one when the track changes. */
@Stable
internal class DieCut(initial: RoundedPolygon) {
    var target = initial
    var morph by mutableStateOf(Morph(initial, initial))
        private set
    val progress = Animatable(1f)

    suspend fun cutTo(
        polygon: RoundedPolygon,
        spec: AnimationSpec<Float> = spring(Spring.DampingRatioLowBouncy, Spring.StiffnessLow),
    ) {
        if (polygon === target) return
        progress.snapTo(0f)
        morph = Morph(target, polygon)
        target = polygon
        progress.animateTo(1f, spec)
    }
}

@Composable
internal fun rememberDieCut(songId: String, cuts: List<RoundedPolygon>): DieCut {
    val index = songId.hashCode().mod(cuts.size)
    val dieCut = remember { DieCut(cuts[index]) }
    var cutFor by remember { mutableStateOf(songId) }
    LaunchedEffect(songId) {
        if (songId == cutFor) return@LaunchedEffect
        cutFor = songId
        // Two songs in a row with the same shape would look like nothing happened.
        dieCut.cutTo(if (cuts[index] === dieCut.target) cuts[(index + 1) % cuts.size] else cuts[index])
    }
    return dieCut
}

/**
 * A value that drifts between [from] and [to] while [active], and springs to [rest]
 * otherwise. Unlike an infinite transition it asks for no frames once it is at rest.
 */
@Composable
internal fun rememberIdleMotion(
    active: Boolean,
    from: Float,
    to: Float,
    rest: Float,
    halfPeriodMs: Int,
): Animatable<Float, *> {
    val value = remember { Animatable(rest) }
    LaunchedEffect(active) {
        if (active) {
            while (true) {
                value.animateTo(to, tween(halfPeriodMs, easing = FastOutSlowInEasing))
                value.animateTo(from, tween(halfPeriodMs, easing = FastOutSlowInEasing))
            }
        } else {
            value.animateTo(rest, spring(stiffness = Spring.StiffnessLow))
        }
    }
    return value
}

// ── Gestures ────────────────────────────────────────────────────────────────

/** Tap for [onTap], hold for the style picker. */
@Composable
internal fun Modifier.coverTaps(
    actions: StyledPlayerActions,
    tapLabel: String,
    onTap: () -> Unit = actions.onPlayPause,
): Modifier = combinedClickable(
    interactionSource = null,
    indication = null,
    onClickLabel = tapLabel,
    onLongClickLabel = stringResource(R.string.player_action_change_style),
    onLongClick = actions.onPickStyle,
    onClick = onTap,
)

@Stable
internal class SwipeSkipState {
    val offset = Animatable(0f)
}

@Composable
internal fun rememberSwipeSkipState(): SwipeSkipState = remember { SwipeSkipState() }

/** Horizontal swipe to skip; past the threshold it commits, short of it the art springs back. */
@Composable
internal fun Modifier.swipeToSkip(state: SwipeSkipState, actions: StyledPlayerActions): Modifier {
    val scope = rememberCoroutineScope()
    val latest by rememberUpdatedState(actions)
    val haptics = LocalHapticFeedback.current
    return pointerInput(state) {
        val threshold = 72.dp.toPx()
        var travelled = 0f
        fun settle() = scope.launch {
            state.offset.animateTo(0f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMediumLow))
        }
        detectHorizontalDragGestures(
            onDragStart = { travelled = 0f },
            onHorizontalDrag = { change, amount ->
                change.consume()
                travelled += amount
                val target = travelled
                scope.launch { state.offset.snapTo(target) }
            },
            onDragEnd = {
                if (abs(travelled) > threshold) {
                    haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                    if (travelled < 0) latest.onNext() else latest.onPrevious()
                }
                settle()
            },
            onDragCancel = { settle() },
        )
    }
}

// ── Buttons ─────────────────────────────────────────────────────────────────

/** Round button that squares up under the finger, as Material 3 Expressive icon buttons do. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun StyleIconButton(
    onClick: () -> Unit,
    painter: Painter,
    description: String,
    container: Color,
    content: Color,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    iconSize: Dp = 22.dp,
) {
    FilledIconButton(
        onClick = onClick,
        shapes = IconButtonDefaults.shapes(),
        colors = IconButtonDefaults.filledIconButtonColors(containerColor = container, contentColor = content),
        modifier = modifier.size(size),
    ) {
        Icon(painter, contentDescription = description, modifier = Modifier.size(iconSize))
    }
}

@Composable
internal fun StyleIconButton(
    onClick: () -> Unit,
    icon: ImageVector,
    description: String,
    container: Color,
    content: Color,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    iconSize: Dp = 22.dp,
) = StyleIconButton(onClick, rememberVectorPainter(icon), description, container, content, modifier, size, iconSize)

/** Colours of a style's toggles, off and on. */
internal data class ToggleColors(
    val container: Color,
    val content: Color,
    val checkedContainer: Color,
    val checkedContent: Color,
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun StyleToggle(
    checked: Boolean,
    onToggle: () -> Unit,
    painter: Painter,
    description: String,
    colors: ToggleColors,
    modifier: Modifier = Modifier.size(48.dp),
    enabled: Boolean = true,
    iconModifier: Modifier = Modifier,
) {
    FilledIconToggleButton(
        checked = checked,
        onCheckedChange = { onToggle() },
        enabled = enabled,
        shapes = IconButtonDefaults.toggleableShapes(),
        colors = IconButtonDefaults.filledIconToggleButtonColors(
            containerColor = colors.container,
            contentColor = colors.content,
            // Busy for a blink while the queue is reshuffled; greying out would only flicker.
            disabledContainerColor = if (checked) colors.checkedContainer else colors.container,
            disabledContentColor = if (checked) colors.checkedContent else colors.content,
            checkedContainerColor = colors.checkedContainer,
            checkedContentColor = colors.checkedContent,
        ),
        modifier = modifier,
    ) {
        Icon(painter, contentDescription = description, modifier = iconModifier.size(22.dp))
    }
}

/** Like, with a pop when it turns on. */
@Composable
internal fun LikeToggle(model: StyledPlayerModel, actions: StyledPlayerActions, colors: ToggleColors, modifier: Modifier = Modifier.size(48.dp)) {
    val pop = remember { Animatable(1f) }
    val burst = rememberLikeBurst(LocalMaterialTheme.current)
    // The first value is just the song's state; only a change by the user should pop.
    var previous by remember(model.song.id) { mutableStateOf(model.isFavorite) }
    LaunchedEffect(model.song.id, model.isFavorite) {
        if (model.isFavorite && !previous) {
            pop.snapTo(0.6f)
            pop.animateTo(1f, spring(0.35f, Spring.StiffnessMediumLow))
        }
        previous = model.isFavorite
    }
    StyleToggle(
        checked = model.isFavorite,
        onToggle = {
            if (!model.isFavorite) burst.fire()
            actions.onFavorite()
        },
        painter = painterResource(if (model.isFavorite) R.drawable.round_favorite_24 else R.drawable.rounded_favorite_24),
        description = stringResource(R.string.player_action_favorite),
        colors = colors,
        modifier = Modifier.likeBurst(burst).then(modifier),
        iconModifier = Modifier.graphicsLayer {
            scaleX = pop.value
            scaleY = pop.value
        },
    )
}

@Composable
internal fun ShuffleToggle(model: StyledPlayerModel, actions: StyledPlayerActions, colors: ToggleColors, modifier: Modifier = Modifier.size(48.dp)) =
    StyleToggle(
        checked = model.isShuffleEnabled,
        onToggle = actions.onShuffle,
        painter = painterResource(R.drawable.rounded_shuffle_24),
        description = stringResource(R.string.player_action_shuffle),
        colors = colors,
        modifier = modifier,
        enabled = !model.isShuffleBusy,
    )

@Composable
internal fun RepeatToggle(model: StyledPlayerModel, actions: StyledPlayerActions, colors: ToggleColors, modifier: Modifier = Modifier.size(48.dp)) =
    StyleToggle(
        checked = model.repeatMode != Player.REPEAT_MODE_OFF,
        onToggle = actions.onRepeat,
        painter = painterResource(
            if (model.repeatMode == Player.REPEAT_MODE_ONE) R.drawable.rounded_repeat_one_24 else R.drawable.rounded_repeat_24
        ),
        description = stringResource(R.string.player_action_repeat),
        colors = colors,
        modifier = modifier,
    )

@Composable
internal fun LyricsButton(actions: StyledPlayerActions, colors: ToggleColors, size: Dp = 48.dp) = StyleIconButton(
    onClick = actions.onLyrics,
    icon = Icons.Rounded.Lyrics,
    description = stringResource(R.string.player_action_lyrics),
    container = colors.container,
    content = colors.content,
    size = size,
)

/** Pause, play, or the expressive loading shape while a stream is still on its way. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun PlayPauseGlyph(model: StyledPlayerModel, size: Dp, color: Color = LocalContentColor.current) {
    if (model.isBuffering) {
        LoadingIndicator(color = color, modifier = Modifier.size(size))
    } else {
        Icon(
            imageVector = if (model.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
            contentDescription = stringResource(
                if (model.isPlaying) R.string.player_action_pause else R.string.player_action_play
            ),
            tint = color,
            modifier = Modifier.size(size),
        )
    }
}

/** Says "tap to play" on styles whose cover is the play button, and shows loading. */
@Composable
internal fun BoxScope.CoverStatus(model: StyledPlayerModel, size: Dp = 64.dp) {
    AnimatedVisibility(
        visible = !model.isPlaying || model.isBuffering,
        enter = fadeIn(tween(180)),
        exit = fadeOut(tween(180)),
        modifier = Modifier.matchParentSize(),
    ) {
        Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.38f)),
            contentAlignment = Alignment.Center,
        ) {
            if (model.isBuffering) PlayPauseGlyph(model, size, Color.White)
            else Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = Color.White, modifier = Modifier.size(size))
        }
    }
}

/** True only once a load has lasted long enough to be worth showing. */
@Composable
internal fun rememberBuffering(waiting: Boolean): Boolean {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(waiting) {
        if (waiting) delay(400)
        shown = waiting
    }
    return shown && waiting
}

/** Collapse on the left; output device, share link and queue on the right. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun StyleTopBar(
    model: StyledPlayerModel,
    actions: StyledPlayerActions,
    container: Color,
    content: Color,
    activeContainer: Color,
    activeContent: Color,
    modifier: Modifier = Modifier,
    extra: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 20.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StyleIconButton(
            onClick = actions.onCollapse,
            painter = painterResource(R.drawable.rounded_keyboard_arrow_down_24),
            description = stringResource(R.string.player_cd_collapse),
            container = container,
            content = content,
            iconSize = 26.dp,
        )
        Spacer(Modifier.weight(1f))
        extra()
        HapticsButton(model, actions, container, content, activeContainer, activeContent)
        CastButton(model, actions, container, content, activeContainer, activeContent)
        SongOptionsButton(actions, container, content)
        QueueButton(actions, container, content)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun CastButton(
    model: StyledPlayerModel,
    actions: StyledPlayerActions,
    container: Color,
    content: Color,
    activeContainer: Color,
    activeContent: Color,
    size: Dp = 44.dp,
) {
    if (model.isCastConnecting) {
        FilledIconButton(
            onClick = actions.onCast,
            shapes = IconButtonDefaults.shapes(),
            colors = IconButtonDefaults.filledIconButtonColors(containerColor = activeContainer, contentColor = activeContent),
            modifier = Modifier.size(size),
        ) {
            LoadingIndicator(color = activeContent, modifier = Modifier.size(28.dp))
        }
        return
    }
    StyleIconButton(
        onClick = actions.onCast,
        painter = painterResource(
            when {
                model.isCasting -> R.drawable.rounded_cast_24
                model.isBluetoothActive -> R.drawable.rounded_bluetooth_24
                else -> R.drawable.rounded_mobile_speaker_24
            }
        ),
        description = stringResource(
            when {
                model.isCasting -> R.string.player_cd_cast
                model.isBluetoothActive -> R.string.player_cd_bluetooth
                else -> R.string.player_cd_local_playback
            }
        ),
        container = if (model.isCasting) activeContainer else container,
        content = if (model.isCasting) activeContent else content,
        size = size,
    )
}

@Composable
internal fun ShareButton(actions: StyledPlayerActions, container: Color, content: Color, size: Dp = 48.dp) = StyleIconButton(
    onClick = actions.onShare,
    painter = painterResource(R.drawable.rounded_share_24),
    description = stringResource(R.string.player_action_share),
    container = container,
    content = content,
    size = size,
)

/** Everything about the song that has no button of its own in the player. */
@Composable
internal fun SongOptionsButton(actions: StyledPlayerActions, container: Color, content: Color) = StyleIconButton(
    onClick = actions.onSongOptions,
    painter = painterResource(R.drawable.rounded_more_vert_24),
    description = stringResource(R.string.song_info_player_open),
    container = container,
    content = content,
)

/** Beats on the vibration motor. */
@Composable
internal fun HapticsButton(
    model: StyledPlayerModel,
    actions: StyledPlayerActions,
    container: Color,
    content: Color,
    activeContainer: Color,
    activeContent: Color,
) {
    val on = model.isHapticsOn ?: return
    StyleToggle(
        checked = on,
        onToggle = actions.onHaptics,
        painter = painterResource(R.drawable.rounded_vibration_24),
        description = stringResource(R.string.extras_haptics_title),
        colors = ToggleColors(container, content, activeContainer, activeContent),
        modifier = Modifier.size(44.dp).onLongPress(stringResource(R.string.extras_haptic_adjust), actions.onHapticsSheet),
    )
}

@Composable
internal fun QueueButton(actions: StyledPlayerActions, container: Color, content: Color, size: Dp = 44.dp) = StyleIconButton(
    onClick = actions.onQueue,
    painter = painterResource(R.drawable.rounded_queue_music_24),
    description = stringResource(R.string.player_cd_open_queue),
    container = container,
    content = content,
    size = size,
)

// ── Text ────────────────────────────────────────────────────────────────────

/** Title opens the album, artist opens the artist. */
@Composable
internal fun StyleTitleText(
    text: String,
    style: TextStyle,
    color: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    maxLines: Int = 1,
    textAlign: TextAlign = TextAlign.Start,
) = Text(
    text = text,
    style = style,
    color = color,
    maxLines = maxLines,
    overflow = TextOverflow.Ellipsis,
    textAlign = textAlign,
    modifier = modifier
        .clip(RoundedCornerShape(8.dp))
        .clickable(onClick = onClick)
        .padding(horizontal = 4.dp, vertical = 2.dp),
)

/** Elapsed time; recomposes once a second, not once a frame. */
@Composable
internal fun ElapsedText(progress: StyleProgress, color: Color, style: TextStyle = MaterialTheme.typography.labelLarge) {
    val seconds by remember(progress) { derivedStateOf { progress.positionMs / 1_000L } }
    Text(formatDuration(seconds * 1_000L), style = style, color = color)
}
