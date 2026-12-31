package com.theveloper.pixelplay.presentation.components.player.styles

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.R
import kotlin.math.abs

/** The cover drifts between expressive shapes while music plays and rests as a circle. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun MorphPlayer(
    model: StyledPlayerModel,
    actions: StyledPlayerActions,
    progress: StyleProgress,
    seekBar: StyledSeekBar,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxSize().background(scheme.surface).navigationBarsPadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        StyleTopBar(
            model, actions, scheme.secondaryContainer, scheme.onSecondaryContainer, scheme.primary, scheme.onPrimary,
        ) {
            LyricsButton(
                actions,
                ToggleColors(scheme.secondaryContainer, scheme.onSecondaryContainer, scheme.primary, scheme.onPrimary),
                44.dp,
            )
        }
        MorphingCover(model, actions, progress, Modifier.weight(1f).fillMaxWidth())
        Column(Modifier.padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            StyleTitleText(
                model.song.title, MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                scheme.onSurface, actions.onAlbum, maxLines = 2, textAlign = TextAlign.Center,
            )
            StyleTitleText(model.song.displayArtist, MaterialTheme.typography.titleMedium, scheme.primary, actions.onArtist, textAlign = TextAlign.Center)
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
                StyleIconButton(actions.onPrevious, Icons.Rounded.SkipPrevious, stringResource(R.string.player_action_previous), Color.Transparent, scheme.onSecondaryContainer, size = 48.dp, iconSize = 28.dp)
                StyleIconButton(actions.onNext, Icons.Rounded.SkipNext, stringResource(R.string.player_action_next), Color.Transparent, scheme.onSecondaryContainer, size = 48.dp, iconSize = 28.dp)
                RepeatToggle(model, actions, toggles)
                ShareButton(actions, Color.Transparent, scheme.onSecondaryContainer)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun MorphingCover(model: StyledPlayerModel, actions: StyledPlayerActions, progress: StyleProgress, modifier: Modifier) {
    val shapes = remember {
        listOf(
            MaterialShapes.Cookie12Sided, MaterialShapes.SoftBurst, MaterialShapes.Sunny,
            MaterialShapes.Puffy, MaterialShapes.Cookie9Sided,
        )
    }
    val cut = remember { DieCut(MaterialShapes.Circle) }
    LaunchedEffect(model.isAlive) {
        if (model.isAlive) {
            var next = 0
            while (true) cut.cutTo(shapes[next++ % shapes.size], tween(2_200, easing = FastOutSlowInEasing))
        } else {
            cut.cutTo(MaterialShapes.Circle)
        }
    }
    val breath = rememberIdleMotion(model.isAlive, from = 0.975f, to = 1.02f, rest = 1f, halfPeriodMs = 2_400)
    val tilt = rememberIdleMotion(model.isAlive, from = -5f, to = 5f, rest = 0f, halfPeriodMs = 3_600)
    val swipe = rememberSwipeSkipState()

    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val cover = (minOf(maxWidth, maxHeight) * 0.74f).coerceAtLeast(1.dp)
        CircularWavyProgressIndicator(
            progress = { progress.fraction },
            color = MaterialTheme.colorScheme.primary,
            trackColor = MaterialTheme.colorScheme.outlineVariant,
            amplitude = { if (model.isAlive) 1f else 0f },
            modifier = Modifier.size(cover + 44.dp),
        )
        Box(
            Modifier
                .size(cover)
                .graphicsLayer {
                    val dx = swipe.offset.value
                    translationX = dx * 0.6f
                    rotationZ = tilt.value + dx / 60f
                    scaleX = breath.value * (1f + (abs(dx) / 2_500f).coerceAtMost(0.08f))
                    scaleY = breath.value
                }
                .morphClip({ cut.morph }, { cut.progress.value })
                .swipeToSkip(swipe, actions)
                .coverTaps(actions, stringResource(R.string.player_action_play)),
        ) {
            StyleArtwork(model.song, model, Modifier.fillMaxSize())
            CoverStatus(model, 72.dp)
        }
    }
}
