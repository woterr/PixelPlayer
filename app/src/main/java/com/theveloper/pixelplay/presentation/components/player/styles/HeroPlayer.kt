package com.theveloper.pixelplay.presentation.components.player.styles

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import com.theveloper.pixelplay.ui.theme.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.ui.theme.GoogleSansRounded

/** A full-bleed cover that melts into the page, over a deck led by one very large play button. */
@Composable
internal fun HeroPlayer(model: StyledPlayerModel, actions: StyledPlayerActions, seekBar: StyledSeekBar) {
    val scheme = MaterialTheme.colorScheme
    val field = if (scheme.surface.luminance() < 0.5f) lerp(scheme.primaryContainer, scheme.surface, 0.5f) else scheme.primaryContainer
    val ink = scheme.onPrimaryContainer
    val swipe = rememberSwipeSkipState()

    Column(Modifier.fillMaxSize().background(field).navigationBarsPadding()) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { translationX = swipe.offset.value * 0.35f }
                    .swipeToSkip(swipe, actions)
                    .coverTaps(actions, stringResource(R.string.player_action_play)),
            ) {
                StyleArtwork(model.song, model, Modifier.fillMaxSize())
            }
            val melt = remember(field) {
                Brush.verticalGradient(
                    0f to field.copy(alpha = 0.45f),
                    0.16f to field.copy(alpha = 0f),
                    0.55f to field.copy(alpha = 0f),
                    0.82f to field.copy(alpha = 0.82f),
                    1f to field,
                )
            }
            Box(Modifier.fillMaxSize().background(melt))
            val glass = field.copy(alpha = 0.78f)
            Row(
                Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 20.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StyleIconButton(
                    actions.onCollapse, painterResource(R.drawable.rounded_keyboard_arrow_down_24),
                    stringResource(R.string.player_cd_collapse), glass, ink, iconSize = 26.dp,
                )
                Box(Modifier.weight(1f))
                LyricsButton(actions, ToggleColors(glass, ink, glass, ink), 44.dp)
                HapticsButton(model, actions, glass, ink, scheme.primary, scheme.onPrimary)
                CastButton(model, actions, glass, ink, scheme.primary, scheme.onPrimary)
                SongOptionsButton(actions, glass, ink)
            }
            Row(
                Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 4.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    StyleTitleText(
                        model.song.title,
                        MaterialTheme.typography.displaySmall.copy(fontFamily = GoogleSansRounded, fontWeight = FontWeight.ExtraBold),
                        ink, actions.onAlbum, maxLines = 2,
                    )
                    StyleTitleText(model.song.displayArtist, MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold), ink, actions.onArtist)
                }
                ShareButton(actions, ink.copy(alpha = 0.10f), ink)
                Spacer(Modifier.width(8.dp))
                LikeToggle(model, actions, ToggleColors(ink.copy(alpha = 0.10f), ink, scheme.primary, scheme.onPrimary))
            }
        }
        Box(Modifier.padding(horizontal = 24.dp, vertical = 4.dp)) { seekBar(ink, ink) }
        BoxWithConstraints(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 16.dp)) {
            val deck = minOf(176.dp, (maxWidth - 12.dp) * 0.48f)
            Row(Modifier.fillMaxWidth().height(deck), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                HeroPlayButton(model, actions, Modifier.size(deck))
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        SkipPill(Icons.Rounded.SkipPrevious, stringResource(R.string.player_action_previous), ink, actions.onPrevious)
                        SkipPill(Icons.Rounded.SkipNext, stringResource(R.string.player_action_next), ink, actions.onNext)
                    }
                    val toggles = ToggleColors(ink.copy(alpha = 0.10f), ink, ink, field)
                    Row(Modifier.height(52.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        ShuffleToggle(model, actions, toggles, Modifier.weight(1f).fillMaxHeight())
                        RepeatToggle(model, actions, toggles, Modifier.weight(1f).fillMaxHeight())
                        StyleToggle(
                            checked = false, onToggle = actions.onQueue,
                            painter = painterResource(R.drawable.rounded_queue_music_24),
                            description = stringResource(R.string.player_cd_open_queue),
                            colors = toggles, modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                    }
                }
            }
        }
    }
}

/** Squarer while playing or pressed, rounder at rest. */
@Composable
private fun HeroPlayButton(model: StyledPlayerModel, actions: StyledPlayerActions, modifier: Modifier) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val corner by animateDpAsState(
        when {
            pressed -> 24.dp
            model.isPlaying -> 44.dp
            else -> 88.dp
        },
        spring(0.6f, 500f),
        label = "heroCorner",
    )
    Surface(
        onClick = actions.onPlayPause,
        shape = RoundedCornerShape(corner.coerceAtLeast(0.dp)),
        color = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
        interactionSource = interaction,
        modifier = modifier,
    ) {
        Box(contentAlignment = Alignment.Center) { PlayPauseGlyph(model, 72.dp) }
    }
}

@Composable
private fun RowScope.SkipPill(icon: ImageVector, description: String, ink: Color, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val corner by animateDpAsState(if (pressed) 16.dp else 40.dp, spring(0.6f, 700f), label = "heroSkip")
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(corner.coerceAtLeast(0.dp)),
        color = ink.copy(alpha = 0.08f),
        contentColor = ink,
        border = BorderStroke(1.5.dp, ink.copy(alpha = 0.45f)),
        interactionSource = interaction,
        modifier = Modifier.weight(1f).fillMaxHeight(),
    ) {
        Box(contentAlignment = Alignment.Center) { Icon(icon, contentDescription = description, modifier = Modifier.size(32.dp)) }
    }
}
