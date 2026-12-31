package com.theveloper.pixelplay.presentation.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Casino
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastFirstOrNull
import androidx.compose.ui.util.fastMinByOrNull
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.presentation.components.MiniPlayerHeight
import com.theveloper.pixelplay.presentation.viewmodel.PlayerViewModel
import com.theveloper.pixelplay.presentation.viewmodel.SpinViewModel
import com.theveloper.pixelplay.ui.theme.GoogleSansRounded
import kotlin.math.abs
import kotlin.random.Random
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

private enum class SpinSource(val label: Int) {
    MIX(R.string.spin_source_mix),
    FOR_YOU(R.string.spin_source_for_you),
    LIKED(R.string.spin_source_liked),
    RECENT(R.string.spin_source_recent),
}

private val RowHeight = 100.dp
private val DiscSize = 72.dp
private const val LAPS = 400
private const val POOL_MAX = 60
private val SpinEasing = CubicBezierEasing(0.12f, 0.72f, 0.18f, 1f)

/**
 * Shuffle you can watch: a drum of covers spins, slows down and lands on a song.
 * Port of the Spin page of Koda (https://github.com/Ivorisnoob/Koda, GPL-3.0).
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SpinScreen(playerViewModel: PlayerViewModel, onBack: () -> Unit, viewModel: SpinViewModel = hiltViewModel()) {
    val curated by playerViewModel.yourMixSongs.collectAsStateWithLifecycle()
    val daily by playerViewModel.dailyMixSongs.collectAsStateWithLifecycle()
    val preview by playerViewModel.homeMixPreviewSongs.collectAsStateWithLifecycle()
    val discover by playerViewModel.discoverSongs.collectAsStateWithLifecycle()
    val discovering by playerViewModel.isDiscoverRefreshing.collectAsStateWithLifecycle()
    val liked by viewModel.liked.collectAsStateWithLifecycle()
    val recent by viewModel.recent.collectAsStateWithLifecycle()

    var source by rememberSaveable { mutableStateOf(SpinSource.MIX) }
    LaunchedEffect(source) {
        if (source == SpinSource.FOR_YOU && discover.isEmpty()) playerViewModel.refreshDiscoverSongs()
    }
    val songs: List<Song>? = when (source) {
        SpinSource.MIX -> curated.ifEmpty { daily.ifEmpty { preview } }
        SpinSource.FOR_YOU -> discover.takeUnless { it.isEmpty() && discovering }
        SpinSource.LIKED -> liked
        SpinSource.RECENT -> recent
    }
    val ids = songs?.map { it.id }
    val pool = remember(source, ids) { songs.orEmpty().distinctBy { it.id }.take(POOL_MAX).shuffled() }

    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val rowPx = with(LocalDensity.current) { RowHeight.toPx() }
    val coverPx = with(LocalDensity.current) { DiscSize.roundToPx() }
    // Covers flash past too quickly to load on the way.
    LaunchedEffect(pool, coverPx) {
        pool.forEach { context.imageLoader.enqueue(ImageRequest.Builder(context).data(it.albumArtUriString).size(coverPx).build()) }
    }

    val drum = remember(pool) { LazyListState(firstVisibleItemIndex = pool.size * (LAPS / 2)) }
    val unfold = remember(pool) { Animatable(0f) }
    val landing = remember { Animatable(0f) }
    val dice = remember { Animatable(0f) }
    var spinning by remember(pool) { mutableStateOf(false) }

    suspend fun spin() {
        if (spinning || pool.isEmpty()) return
        spinning = true
        try {
            val steps = pool.size.coerceIn(8, 20) + Random.nextInt(1, pool.size.coerceAtLeast(2) + 1)
            val duration = (1_700 + steps * 24).coerceAtMost(3_000)
            scope.launch { dice.animateTo(dice.value + 720f, tween(duration, easing = SpinEasing)) }
            drum.spinBy(steps, rowPx, duration)
            haptics.performHapticFeedback(HapticFeedbackType.Confirm)
            scope.launch { landing.animateTo(0f, spring(0.35f, 420f), initialVelocity = 7f) }
        } finally {
            spinning = false
        }
    }
    LaunchedEffect(pool) {
        if (pool.isEmpty()) return@LaunchedEffect
        launch { unfold.animateTo(1f, spring(0.86f, Spring.StiffnessLow)) }
        // Opening the page is already asking for a spin; wait only until the drum is laid out.
        snapshotFlow { drum.layoutInfo.visibleItemsInfo.isNotEmpty() }.collect { ready -> if (ready) spin() }
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(start = 16.dp, end = 20.dp, top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilledTonalIconButton(onClick = onBack, shapes = IconButtonDefaults.shapes(), modifier = Modifier.size(48.dp)) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.common_back))
            }
            Column(Modifier.padding(start = 16.dp)) {
                Text(
                    stringResource(R.string.spin_title),
                    style = MaterialTheme.typography.headlineLarge.copy(fontFamily = GoogleSansRounded, fontWeight = FontWeight.Bold),
                )
                Text(
                    stringResource(R.string.spin_subtitle), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        SourceRow(source, onSelect = { if (!spinning) source = it })
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                pool.isNotEmpty() -> Drum(
                    pool, drum, rowPx, coverPx, unfold, landing,
                    onPlay = { song -> playerViewModel.playSongs(pool.startingAt(song), song, context.getString(R.string.spin_title)) },
                )
                songs == null -> LoadingIndicator(Modifier.align(Alignment.Center).size(64.dp))
                else -> Text(
                    stringResource(R.string.spin_empty), style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.align(Alignment.Center),
                )
            }
            val page = MaterialTheme.colorScheme.surface
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(0f to page.copy(alpha = 0f), 0.4f to page.copy(alpha = 0.9f), 1f to page))
                    .navigationBarsPadding()
                    .padding(start = 20.dp, end = 20.dp, top = 40.dp, bottom = MiniPlayerHeight + 24.dp),
            ) {
                Button(
                    onClick = { scope.launch { spin() } },
                    enabled = pool.isNotEmpty() && !spinning,
                    shapes = ButtonDefaults.shapes(),
                    // Opaque: rows pass underneath, and the default disabled colour is see-through.
                    colors = ButtonDefaults.buttonColors(disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
                    modifier = Modifier.fillMaxWidth().height(64.dp),
                ) {
                    Icon(Icons.Rounded.Casino, contentDescription = null, modifier = Modifier.size(26.dp).graphicsLayer { rotationZ = dice.value })
                    Spacer(Modifier.width(10.dp))
                    Text(stringResource(R.string.spin_action), style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
                }
            }
        }
    }
}

/** The landed song first, then the drum's order from there on. */
private fun List<Song>.startingAt(song: Song): List<Song> {
    val index = indexOfFirst { it.id == song.id }
    return if (index <= 0) this else drop(index) + take(index)
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SourceRow(selected: SpinSource, onSelect: (SpinSource) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
        SpinSource.entries.forEachIndexed { index, entry ->
            ToggleButton(
                checked = entry == selected,
                onCheckedChange = { onSelect(entry) },
                shapes = when (index) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    SpinSource.entries.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
                colors = ToggleButtonDefaults.toggleButtonColors(
                    containerColor = scheme.surfaceContainerHigh, contentColor = scheme.onSurface,
                    checkedContainerColor = scheme.primary, checkedContentColor = scheme.onPrimary,
                ),
            ) { Text(stringResource(entry.label)) }
        }
    }
}

@Composable
private fun Drum(
    pool: List<Song>,
    state: LazyListState,
    rowPx: Float,
    coverPx: Int,
    unfold: Animatable<Float, AnimationVector1D>,
    landing: Animatable<Float, AnimationVector1D>,
    onPlay: (Song) -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val settled by remember(state) { derivedStateOf { if (state.isScrollInProgress) -1 else state.centeredIndex() } }
    LaunchedEffect(state) {
        var last = 0L
        snapshotFlow { state.centeredIndex() }.drop(1).collect {
            val now = System.nanoTime()
            if (now - last >= 40_000_000L) {
                haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                last = now
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // The button and mini player cover the lower part, so the middle of the drum sits higher.
        val covered = MiniPlayerHeight + 88.dp
        val edge = ((maxHeight - covered - RowHeight) / 2).coerceAtLeast(0.dp)
        LazyColumn(
            state = state,
            flingBehavior = rememberSnapFlingBehavior(state, SnapPosition.Center),
            contentPadding = PaddingValues(top = edge, bottom = edge + covered),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(count = pool.size * LAPS, key = { it }, contentType = { 0 }) { index ->
                val song = pool[index % pool.size]
                val chosen = index == settled
                DrumRow(
                    song, chosen, coverPx,
                    onTap = {
                        if (chosen) onPlay(song) else scope.launch {
                            state.animateScrollBy(state.distanceFromCenter(index, rowPx) * rowPx, spring(0.8f, Spring.StiffnessMediumLow))
                        }
                    },
                    modifier = Modifier.height(RowHeight).graphicsLayer { drumFace(state, index, rowPx, unfold.value, landing.value) },
                )
            }
        }
    }
}

/** Bends a flat list into the face of a drum. Runs in the layer phase: scrolling recomposes nothing. */
private fun GraphicsLayerScope.drumFace(state: LazyListState, index: Int, rowPx: Float, unfold: Float, landing: Float) {
    val d = state.distanceFromCenter(index, rowPx)
    val a = abs(d)
    val local = (unfold * 1.6f - a * 0.18f).coerceIn(0f, 1f)
    val scale = (1f - 0.07f * a).coerceAtLeast(0.62f) * (0.86f + 0.14f * local) * (1f + 0.05f * landing * (1f - a).coerceAtLeast(0f))
    translationY = -d * rowPx * (1f - local)
    translationX = (a * a * 7.dp.toPx()).coerceAtMost(56.dp.toPx())
    rotationX = (-d * 14f).coerceIn(-72f, 72f)
    cameraDistance = 12f * density
    scaleX = scale
    scaleY = scale
    alpha = (1f - 0.2f * a).coerceIn(0f, 1f) * local
    compositingStrategy = CompositingStrategy.ModulateAlpha
    transformOrigin = TransformOrigin(0.1f, 0.5f)
}

/** Items are laid out from 0 between the content paddings, so the middle ignores them. */
private fun LazyListState.middle(): Float = with(layoutInfo) { (viewportStartOffset + beforeContentPadding + viewportEndOffset - afterContentPadding) / 2f }

private fun LazyListState.centeredIndex(): Int {
    val middle = middle()
    return layoutInfo.visibleItemsInfo.fastMinByOrNull { abs(it.offset + it.size / 2f - middle) }?.index ?: firstVisibleItemIndex
}

private fun LazyListState.distanceFromCenter(index: Int, rowPx: Float): Float {
    val item = layoutInfo.visibleItemsInfo.fastFirstOrNull { it.index == index }
        ?: return if (index < firstVisibleItemIndex) -6f else 6f
    return (item.offset + item.size / 2f - middle()) / rowPx
}

private suspend fun LazyListState.spinBy(steps: Int, rowPx: Float, durationMs: Int) {
    val distance = (steps + distanceFromCenter(centeredIndex(), rowPx)) * rowPx
    val overshoot = rowPx * 0.2f
    animateScrollBy(distance + overshoot, tween(durationMs, easing = SpinEasing))
    animateScrollBy(-overshoot, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMediumLow))
}

@Composable
private fun DrumRow(song: Song, centered: Boolean, coverPx: Int, onTap: () -> Unit, modifier: Modifier) {
    val pill = animateFloatAsState(if (centered) 1f else 0f, spring(0.72f, Spring.StiffnessMediumLow), label = "spinPill")
    val pillColor = MaterialTheme.colorScheme.secondaryContainer
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .drawBehind {
                if (pill.value > 0.01f) drawRoundRect(pillColor, alpha = pill.value.coerceIn(0f, 1f), cornerRadius = CornerRadius(size.height / 2f))
            }
            .clip(CircleShape)
            .clickable(onClick = onTap)
            .padding(start = 8.dp, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Disc(song, centered, coverPx, pill)
        Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
            Text(song.title, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                song.displayArtist, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        AnimatedVisibility(
            visible = centered,
            enter = scaleIn(spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium), initialScale = 0.6f) + fadeIn(tween(150)),
            exit = scaleOut(targetScale = 0.6f) + fadeOut(tween(120)),
        ) {
            // The whole pill plays, so this is a label and not a second button.
            Row(
                Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.primary).padding(start = 12.dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(20.dp))
                Text(
                    stringResource(R.string.player_action_play), color = MaterialTheme.colorScheme.onPrimary,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), modifier = Modifier.padding(start = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun Disc(song: Song, turning: Boolean, coverPx: Int, pill: State<Float>) {
    val context = LocalContext.current
    val rotation = remember { Animatable(0f) }
    LaunchedEffect(turning) {
        while (turning) {
            rotation.snapTo(rotation.value % 360f)
            rotation.animateTo(rotation.value + 360f, tween(9_000, easing = LinearEasing))
        }
    }
    val request = remember(song.id, coverPx) {
        ImageRequest.Builder(context).data(song.albumArtUriString).size(coverPx).crossfade(false).build()
    }
    Box(
        Modifier
            .size(DiscSize)
            .graphicsLayer {
                val grow = 0.88f + 0.12f * pill.value
                scaleX = grow
                scaleY = grow
                rotationZ = rotation.value
            }
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center,
    ) {
        val placeholder = painterResource(R.drawable.ic_music_placeholder)
        AsyncImage(
            model = request, contentDescription = null, contentScale = ContentScale.Crop,
            error = placeholder, fallback = placeholder, modifier = Modifier.fillMaxSize(),
        )
        Box(Modifier.size(DiscSize * 0.16f).clip(CircleShape).background(MaterialTheme.colorScheme.surface))
    }
}
