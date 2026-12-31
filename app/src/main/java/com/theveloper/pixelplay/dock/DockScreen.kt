package com.theveloper.pixelplay.dock

import android.text.format.DateFormat
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.rememberLazyListState
import com.theveloper.pixelplay.ui.theme.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.size.Size
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.model.Lyrics
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.presentation.components.SmartImage
import com.theveloper.pixelplay.presentation.components.SyncedLyricsList
import java.util.Date
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow

@Composable
internal fun DockScreen(
    song: StateFlow<Song?>,
    lyrics: StateFlow<Lyrics?>,
    isPlaying: StateFlow<Boolean>,
    position: StateFlow<Long>,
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

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onExit)
    ) {
        current?.let {
            SmartImage(
                model = it.albumArtUriString,
                contentDescription = null,
                modifier = Modifier.fillMaxSize().blur(80.dp).alpha(0.28f),
            )
        }
        val wide = maxWidth > maxHeight
        val content = Modifier.fillMaxSize().padding(40.dp).offset(driftX, driftY)
        val playingSong = current
        if (playingSong == null) {
            Box(content, contentAlignment = Alignment.Center) { Clock(minute, large = true) }
        } else {
            val info: @Composable (Modifier) -> Unit = { modifier ->
                NowPlaying(playingSong, playing, minute, wide, onPrevious, onPlayPause, onNext, modifier)
            }
            val synced = words?.synced.orEmpty()
            when {
                synced.isEmpty() -> Box(content, contentAlignment = Alignment.Center) { info(Modifier.fillMaxWidth(if (wide) 0.6f else 1f)) }
                wide -> Row(content, horizontalArrangement = Arrangement.spacedBy(40.dp), verticalAlignment = Alignment.CenterVertically) {
                    info(Modifier.weight(0.42f))
                    Karaoke(synced, position, playing, Modifier.weight(0.58f).fillMaxHeight())
                }
                else -> Column(content, verticalArrangement = Arrangement.spacedBy(24.dp)) {
                    info(Modifier.fillMaxWidth())
                    Karaoke(synced, position, playing, Modifier.weight(1f).fillMaxWidth())
                }
            }
        }
    }
}

@Composable
private fun Clock(minute: Int, large: Boolean) {
    val context = LocalContext.current
    val time = remember(minute) { DateFormat.getTimeFormat(context).format(Date()) }
    Text(
        text = time,
        style = if (large) MaterialTheme.typography.displayLarge.copy(fontSize = 96.sp) else MaterialTheme.typography.headlineMedium,
        color = Color.White.copy(alpha = 0.8f),
        fontWeight = FontWeight.Light,
    )
}

@Composable
private fun NowPlaying(
    song: Song,
    playing: Boolean,
    minute: Int,
    wide: Boolean,
    onPrevious: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier,
) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Clock(minute, large = false)
        SmartImage(
            model = song.albumArtUriString,
            contentDescription = null,
            shape = RoundedCornerShape(28.dp),
            targetSize = Size(720, 720),
            modifier = Modifier.fillMaxWidth(if (wide) 0.62f else 0.5f).aspectRatio(1f),
        )
        Text(
            text = song.title,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = Color.White,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
        Text(
            text = song.displayArtist,
            style = MaterialTheme.typography.titleMedium,
            color = Color.White.copy(alpha = 0.7f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            IconButton(onClick = onPrevious) {
                Icon(Icons.Rounded.SkipPrevious, stringResource(R.string.dock_previous), tint = Color.White)
            }
            FilledIconButton(onClick = onPlayPause, modifier = Modifier.size(56.dp)) {
                Icon(
                    if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    stringResource(if (playing) R.string.dock_pause else R.string.common_play),
                )
            }
            IconButton(onClick = onNext) {
                Icon(Icons.Rounded.SkipNext, stringResource(R.string.dock_next), tint = Color.White)
            }
        }
    }
}

@Composable
private fun Karaoke(
    lines: List<com.theveloper.pixelplay.data.model.SyncedLine>,
    position: StateFlow<Long>,
    playing: Boolean,
    modifier: Modifier,
) {
    SyncedLyricsList(
        lines = lines,
        listState = rememberLazyListState(),
        playbackPositionFlow = position,
        lyricsSyncOffset = 0,
        isPlaying = playing,
        accentColor = Color.White,
        textStyle = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
        onLineClick = {},
        highlightZoneFraction = 0.3f,
        highlightOffsetDp = 32.dp,
        autoscrollAnimationSpec = tween(450),
        modifier = modifier,
    )
}

private val DRIFT = listOf(0 to 0, 10 to -6, 4 to 10, -10 to 6, -4 to -10, 8 to 8, -8 to -4)
