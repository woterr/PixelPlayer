package com.theveloper.pixelplay.presentation.components.player.styles

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.media3.common.Player
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.ui.effects.onLongPress
import com.theveloper.pixelplay.utils.formatDuration

private val TileShape = RoundedCornerShape(22.dp)
private val TileGap = 8.dp

/** Every control is a tile on a board; a pressed tile grows and squeezes its neighbours. */
@Composable
internal fun BentoPlayer(model: StyledPlayerModel, actions: StyledPlayerActions, progress: StyleProgress) {
    val scheme = MaterialTheme.colorScheme
    val tile = scheme.surfaceContainerHigh
    val onTile = scheme.onSurface
    val swipe = rememberSwipeSkipState()
    val corner = rememberIdleMotion(model.isAlive, from = 28f, to = 52f, rest = 32f, halfPeriodMs = 2_600)

    Column(
        Modifier
            .fillMaxSize()
            .background(scheme.surfaceContainerLowest)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(TileGap),
    ) {
        Row(Modifier.fillMaxWidth().height(52.dp), horizontalArrangement = Arrangement.spacedBy(TileGap)) {
            IconTile(painterResource(R.drawable.rounded_keyboard_arrow_down_24), stringResource(R.string.player_cd_collapse), tile, onTile, actions.onCollapse)
            Box(Modifier.weight(2.4f).fillMaxHeight().clip(TileShape).background(tile), contentAlignment = Alignment.Center) {
                Text(
                    stringResource(R.string.player_now_playing).uppercase(),
                    style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 0.16.em, fontWeight = FontWeight.SemiBold),
                    color = onTile, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 8.dp),
                )
            }
            model.isHapticsOn?.let { on ->
                ToggleTile(on, painterResource(R.drawable.rounded_vibration_24), stringResource(R.string.extras_haptics_title), tile, onTile, Modifier.onLongPress(stringResource(R.string.extras_haptic_adjust), actions.onHapticsSheet), actions.onHaptics)
            }
            CastTile(model, actions, tile, onTile)
            IconTile(painterResource(R.drawable.rounded_more_vert_24), stringResource(R.string.song_info_player_open), tile, onTile, actions.onSongOptions)
        }
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .graphicsLayer {
                    translationX = swipe.offset.value * 0.5f
                    shape = RoundedCornerShape(corner.value.dp)
                    clip = true
                }
                .swipeToSkip(swipe, actions)
                .coverTaps(actions, stringResource(R.string.player_action_play)),
        ) {
            StyleArtwork(model.song, model, Modifier.fillMaxSize())
        }
        Column(Modifier.fillMaxWidth().clip(TileShape).background(tile).padding(horizontal = 14.dp, vertical = 10.dp)) {
            StyleTitleText(model.song.title, MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), onTile, actions.onAlbum)
            StyleTitleText(model.song.displayArtist, MaterialTheme.typography.bodyMedium, scheme.onSurfaceVariant, actions.onArtist)
        }
        val fill = scheme.primaryContainer
        Row(
            Modifier
                .fillMaxWidth()
                .height(60.dp)
                .clip(TileShape)
                .background(tile)
                .drawBehind { drawRect(fill, size = Size(size.width * progress.fraction, size.height)) }
                .scrubbable(progress, stringResource(R.string.player_action_seek))
                .padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            ElapsedText(progress, scheme.onPrimaryContainer.takeIf { progress.fractionPast(0.16f) } ?: onTile)
            Text(
                formatDuration(model.durationMs), style = MaterialTheme.typography.labelLarge,
                color = scheme.onPrimaryContainer.takeIf { progress.fractionPast(0.9f) } ?: onTile,
            )
        }
        Row(Modifier.fillMaxWidth().height(80.dp), horizontalArrangement = Arrangement.spacedBy(TileGap)) {
            val skip = scheme.secondaryContainer
            val onSkip = scheme.onSecondaryContainer
            Tile(actions.onPrevious, skip, onSkip, stringResource(R.string.player_action_previous)) {
                Icon(Icons.Rounded.SkipPrevious, null, Modifier.size(32.dp))
            }
            Tile(
                actions.onPlayPause, scheme.primary, scheme.onPrimary,
                stringResource(if (model.isPlaying) R.string.player_action_pause else R.string.player_action_play),
                weight = 1.6f,
            ) { PlayPauseGlyph(model, 40.dp) }
            Tile(actions.onNext, skip, onSkip, stringResource(R.string.player_action_next)) {
                Icon(Icons.Rounded.SkipNext, null, Modifier.size(32.dp))
            }
        }
        Row(Modifier.fillMaxWidth().height(56.dp), horizontalArrangement = Arrangement.spacedBy(TileGap)) {
            ToggleTile(
                model.isFavorite, painterResource(if (model.isFavorite) R.drawable.round_favorite_24 else R.drawable.rounded_favorite_24),
                stringResource(R.string.player_action_favorite), tile, onTile, onClick = actions.onFavorite,
            )
            ToggleTile(
                model.isShuffleEnabled, painterResource(R.drawable.rounded_shuffle_24),
                stringResource(R.string.player_action_shuffle), tile, onTile,
            ) { if (!model.isShuffleBusy) actions.onShuffle() }
            ToggleTile(
                model.repeatMode != Player.REPEAT_MODE_OFF,
                painterResource(if (model.repeatMode == Player.REPEAT_MODE_ONE) R.drawable.rounded_repeat_one_24 else R.drawable.rounded_repeat_24),
                stringResource(R.string.player_action_repeat), tile, onTile, onClick = actions.onRepeat,
            )
            IconTile(painterResource(R.drawable.rounded_share_24), stringResource(R.string.player_action_share), tile, onTile, actions.onShare)
            IconTile(rememberVectorPainter(Icons.Rounded.Lyrics), stringResource(R.string.player_action_lyrics), tile, onTile, actions.onLyrics)
            val upNext = model.queue.getOrNull(model.queueIndex + 1)?.title ?: stringResource(R.string.player_queue_end)
            Tile(actions.onQueue, tile, onTile, stringResource(R.string.player_cd_open_queue), weight = 2f) {
                Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(painterResource(R.drawable.rounded_queue_music_24), null, Modifier.size(20.dp))
                    Text(upNext, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun StyleProgress.fractionPast(limit: Float): Boolean {
    val past by remember(this, limit) { androidx.compose.runtime.derivedStateOf { fraction > limit } }
    return past
}

@Composable
private fun RowScope.Tile(
    onClick: () -> Unit,
    container: Color,
    content: Color,
    description: String,
    weight: Float = 1f,
    checked: Boolean? = null,
    modifier: Modifier = Modifier,
    body: @Composable () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val grow by animateFloatAsState(
        if (pressed) 1.35f else 1f,
        spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium),
        label = "bentoSquish",
    )
    Surface(
        onClick = onClick,
        shape = TileShape,
        color = container,
        contentColor = content,
        interactionSource = interaction,
        modifier = modifier
            .weight(weight * grow)
            .fillMaxHeight()
            .semantics {
                contentDescription = description
                role = if (checked == null) Role.Button else Role.Checkbox
                if (checked != null) toggleableState = ToggleableState(checked)
            },
    ) {
        Box(contentAlignment = Alignment.Center) { body() }
    }
}

@Composable
private fun RowScope.IconTile(painter: Painter, description: String, container: Color, content: Color, onClick: () -> Unit) =
    Tile(onClick, container, content, description) { Icon(painter, null, Modifier.size(22.dp)) }

@Composable
private fun RowScope.ToggleTile(
    checked: Boolean,
    painter: Painter,
    description: String,
    container: Color,
    content: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) = Tile(
    onClick,
    if (checked) MaterialTheme.colorScheme.primary else container,
    if (checked) MaterialTheme.colorScheme.onPrimary else content,
    description,
    checked = checked,
    modifier = modifier,
) { Icon(painter, null, Modifier.size(22.dp)) }

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun RowScope.CastTile(model: StyledPlayerModel, actions: StyledPlayerActions, container: Color, content: Color) {
    val active = model.isCasting || model.isCastConnecting
    Tile(
        actions.onCast,
        if (active) MaterialTheme.colorScheme.primary else container,
        if (active) MaterialTheme.colorScheme.onPrimary else content,
        stringResource(if (model.isCastConnecting) R.string.player_connecting else R.string.player_cd_cast),
    ) {
        if (model.isCastConnecting) {
            LoadingIndicator(color = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(28.dp))
        } else {
            Icon(
                painterResource(
                    when {
                        model.isCasting -> R.drawable.rounded_cast_24
                        model.isBluetoothActive -> R.drawable.rounded_bluetooth_24
                        else -> R.drawable.rounded_mobile_speaker_24
                    }
                ),
                null, Modifier.size(22.dp),
            )
        }
    }
}
