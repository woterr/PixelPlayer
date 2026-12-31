package com.theveloper.pixelplay.presentation.components.player.styles

import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.utils.formatDuration
import kotlinx.coroutines.delay

private const val ART_FRACTION = 0.70f
private const val CHROME_TIMEOUT_MS = 5_000L

/** The cover fills the screen; the controls fade away after a while and return on a tap. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun CanvasPlayer(model: StyledPlayerModel, actions: StyledPlayerActions, progress: StyleProgress) {
    val context = LocalContext.current
    val accessibility = remember(context) { context.getSystemService(AccessibilityManager::class.java) }
    var chromeVisible by remember { mutableStateOf(true) }
    var touches by remember { mutableIntStateOf(0) }
    LaunchedEffect(model.isAlive, touches, chromeVisible) {
        if (!model.isAlive) {
            chromeVisible = true
        } else if (chromeVisible && accessibility?.isTouchExplorationEnabled != true) {
            delay(CHROME_TIMEOUT_MS)
            chromeVisible = false
        }
    }
    val chrome = animateFloatAsState(if (chromeVisible) 1f else 0f, tween(420), label = "canvasChrome")
    // Always dark whatever the theme, because the text on it is white; tinted by the cover.
    val ground = lerp(MaterialTheme.colorScheme.primary, Color.Black, 0.88f)
    val swipe = rememberSwipeSkipState()

    Box(
        Modifier
            .fillMaxSize()
            .background(ground)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    touches++
                }
            },
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .fillMaxHeight(ART_FRACTION)
                .graphicsLayer { translationX = swipe.offset.value * 0.35f }
                .swipeToSkip(swipe, actions)
                .coverTaps(actions, stringResource(R.string.player_action_show_controls)) { chromeVisible = !chromeVisible },
        ) {
            StyleArtwork(model.song, model, Modifier.fillMaxSize())
        }
        // Reaches solid ground just above the lower edge of the cover, so no seam shows.
        val scrim = remember(ground) {
            Brush.verticalGradient(
                0f to Color.Black.copy(alpha = 0.42f),
                0.14f to Color.Transparent,
                0.42f to Color.Transparent,
                ART_FRACTION - 0.02f to ground,
                1f to ground,
            )
        }
        Box(Modifier.fillMaxSize().background(scrim))

        val glass = Color.Black.copy(alpha = 0.35f)
        StyleTopBar(
            model, actions, glass, Color.White, Color.White, Color.Black,
            Modifier.graphicsLayer { alpha = chrome.value },
        )
        Column(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(horizontal = 20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    StyleTitleText(
                        model.song.title, MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                        Color.White, actions.onAlbum, maxLines = 2,
                    )
                    StyleTitleText(model.song.displayArtist, MaterialTheme.typography.titleMedium, Color.White.copy(alpha = 0.8f), actions.onArtist)
                }
                Row(Modifier.graphicsLayer { alpha = chrome.value }) {
                    val plain = ToggleColors(Color.Transparent, Color.White, Color.White, Color.Black)
                    LikeToggle(model, actions, plain)
                    ShareButton(actions, Color.Transparent, Color.White)
                    LyricsButton(actions, plain)
                }
            }
            Spacer(Modifier.height(8.dp))
            Canvas(
                Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .scrubbable(progress, stringResource(R.string.player_action_seek)),
            ) {
                val track = 14.dp.toPx()
                val gap = 7.dp.toPx()
                val handle = 4.dp.toPx()
                val top = (size.height - track) / 2f
                val x = progress.fraction * (size.width - handle) + handle / 2f
                val radius = CornerRadius(track / 2f)
                if (x > gap) drawRoundRect(Color.White, Offset(0f, top), Size(x - gap, track), radius)
                if (x + gap < size.width) {
                    drawRoundRect(Color.White.copy(alpha = 0.32f), Offset(x + gap, top), Size(size.width - x - gap, track), radius)
                }
                drawRoundRect(Color.White, Offset(x - handle / 2f, 4.dp.toPx()), Size(handle, size.height - 8.dp.toPx()), CornerRadius(handle / 2f))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                ElapsedText(progress, Color.White.copy(alpha = 0.8f))
                Text(formatDuration(model.durationMs), style = MaterialTheme.typography.labelLarge, color = Color.White.copy(alpha = 0.8f))
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp, bottom = 20.dp)
                    .graphicsLayer { alpha = chrome.value },
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val toggles = ToggleColors(Color.Transparent, Color.White, Color.White.copy(alpha = 0.9f), Color.Black)
                ShuffleToggle(model, actions, toggles)
                StyleIconButton(actions.onPrevious, Icons.Rounded.SkipPrevious, stringResource(R.string.player_action_previous), Color.Transparent, Color.White, size = 56.dp, iconSize = 32.dp)
                FilledIconButton(
                    onClick = actions.onPlayPause,
                    shapes = IconButtonDefaults.shapes(),
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color.White, contentColor = Color.Black),
                    modifier = Modifier.size(76.dp),
                ) { PlayPauseGlyph(model, 38.dp) }
                StyleIconButton(actions.onNext, Icons.Rounded.SkipNext, stringResource(R.string.player_action_next), Color.Transparent, Color.White, size = 56.dp, iconSize = 32.dp)
                RepeatToggle(model, actions, toggles)
            }
        }
        // Faded buttons must not take taps: the first touch only brings them back.
        if (!chromeVisible) {
            Box(
                Modifier
                    .fillMaxSize()
                    .swipeToSkip(swipe, actions)
                    .coverTaps(actions, stringResource(R.string.player_action_show_controls)) { chromeVisible = true },
            )
        }
    }
}
