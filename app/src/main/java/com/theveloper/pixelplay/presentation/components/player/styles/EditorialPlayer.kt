package com.theveloper.pixelplay.presentation.components.player.styles

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.theveloper.pixelplay.R

/** Two tones only: the field and its ink. Die-cut cover, serif headline, a word for a play button. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun EditorialPlayer(model: StyledPlayerModel, actions: StyledPlayerActions, seekBar: StyledSeekBar) {
    val field = MaterialTheme.colorScheme.primaryContainer
    val ink = MaterialTheme.colorScheme.onPrimaryContainer
    val cuts = remember {
        listOf(
            MaterialShapes.Flower, MaterialShapes.Clover4Leaf, MaterialShapes.Puffy,
            MaterialShapes.Cookie12Sided, MaterialShapes.SoftBurst,
        )
    }
    val cut = rememberDieCut(model.song.id, cuts)
    val swipe = rememberSwipeSkipState()

    Column(Modifier.fillMaxSize().background(field).navigationBarsPadding()) {
        StyleTopBar(
            model, actions,
            container = ink, content = field,
            activeContainer = MaterialTheme.colorScheme.primary,
            activeContent = MaterialTheme.colorScheme.onPrimary,
        )
        Box(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = 28.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .aspectRatio(1f)
                    .graphicsLayer {
                        translationX = swipe.offset.value * 0.6f
                        rotationZ = swipe.offset.value / 60f
                    }
                    .morphClip({ cut.morph }, { cut.progress.value })
                    .swipeToSkip(swipe, actions)
                    .coverTaps(actions, stringResource(R.string.player_action_play)),
            ) {
                StyleArtwork(model.song, model, Modifier.fillMaxSize())
            }
        }

        Column(Modifier.padding(horizontal = 24.dp)) {
            // A single long word would otherwise be broken in the middle at the largest size.
            val longestWord = remember(model.song.title) { model.song.title.split(' ').maxOf { it.length }.coerceAtLeast(1) }
            BasicText(
                text = model.song.title,
                style = TextStyle(
                    color = ink,
                    fontFamily = FontFamily.Serif,
                    fontStyle = FontStyle.Italic,
                    fontWeight = FontWeight.Black,
                    letterSpacing = (-0.02).em,
                    lineHeight = 1.05.em,
                ),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                autoSize = TextAutoSize.StepBased(
                    minFontSize = 28.sp,
                    maxFontSize = (460f / longestWord).coerceIn(30f, 60f).sp,
                    stepSize = 2.sp,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (model.song.title.length > 12) 108.dp else 72.dp)
                    .clickable(interactionSource = null, indication = null, onClick = actions.onAlbum),
            )
            StyleTitleText(
                text = model.song.displayArtist.uppercase(),
                style = MaterialTheme.typography.labelLarge.copy(letterSpacing = 0.14.em),
                color = ink,
                onClick = actions.onArtist,
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = actions.onPlayPause,
                    shapes = ButtonDefaults.shapes(),
                    colors = ButtonDefaults.buttonColors(containerColor = ink, contentColor = field),
                    modifier = Modifier.weight(1f).height(80.dp),
                ) {
                    if (model.isBuffering) {
                        PlayPauseGlyph(model, 44.dp)
                    } else {
                        Text(
                            text = stringResource(if (model.isPlaying) R.string.player_action_pause else R.string.player_action_play).uppercase(),
                            style = MaterialTheme.typography.headlineSmall.copy(letterSpacing = 0.12.em, fontWeight = FontWeight.Bold),
                            maxLines = 1,
                        )
                    }
                }
                StyleIconButton(
                    actions.onNext, Icons.Rounded.SkipNext, stringResource(R.string.player_action_next),
                    container = ink, content = field, size = 80.dp, iconSize = 34.dp,
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StyleIconButton(
                    actions.onPrevious, Icons.Rounded.SkipPrevious, stringResource(R.string.player_action_previous),
                    container = ink, content = field, size = 80.dp, iconSize = 34.dp,
                )
                Box(Modifier.weight(1f)) { seekBar(ink, ink) }
            }
        }
        val toggles = ToggleColors(Color.Transparent, ink, ink, field)
        Row(
            Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        ) {
            LikeToggle(model, actions, toggles)
            ShuffleToggle(model, actions, toggles)
            RepeatToggle(model, actions, toggles)
            ShareButton(actions, toggles.container, toggles.content)
            LyricsButton(actions, toggles)
        }
    }
}
