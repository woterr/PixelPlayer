package com.theveloper.pixelplay.dock

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.theveloper.pixelplay.presentation.components.SyncedLyricsList
import kotlin.math.sin

@Composable
internal fun DockDesignContent(design: DockDesign, state: DockState) {
    when (design) {
        DockDesign.AURORA -> Aurora(state)
        DockDesign.POSTER -> Poster(state)
        DockDesign.TURNTABLE -> Turntable(state)
        DockDesign.STAGE -> Stage(state)
        DockDesign.NIGHT -> NightClock(state)
    }
}

/** Flowing color, the cover, and all the lyrics. */
@Composable
private fun Aurora(state: DockState) {
    FlowingColors(state.colors)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth > maxHeight
        val hasLyrics = state.lines.isNotEmpty()
        val high = maxHeight
        val across = maxWidth
        when {
            wide -> Row(
                Modifier.fillMaxSize().padding(horizontal = 56.dp, vertical = 40.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val side = minOf(high * 0.56f, across * 0.32f)
                Column(Modifier.width(side)) {
                    DockArt(state.cover, Modifier.size(side).shadow(36.dp, RectangleShape))
                    if (hasLyrics) {
                        Spacer(Modifier.height(20.dp))
                        SongText(state, 24, Color.White)
                    }
                }
                Spacer(Modifier.width(56.dp))
                if (hasLyrics) Lyrics(state, 38, Modifier.weight(1f).fillMaxHeight())
                else BigTitle(state, Color.White, Modifier.weight(1f))
            }
            hasLyrics -> Column(Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 64.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    DockArt(state.cover, Modifier.size(84.dp).shadow(20.dp, RectangleShape))
                    Column(Modifier.padding(start = 18.dp)) { SongText(state, 20, Color.White) }
                }
                Spacer(Modifier.height(28.dp))
                Lyrics(state, 32, Modifier.weight(1f).fillMaxWidth())
            }
            else -> Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center) {
                DockArt(state.cover, Modifier.fillMaxWidth().aspectRatio(1f).shadow(36.dp, RectangleShape))
                Spacer(Modifier.height(28.dp))
                SongText(state, 30, Color.White)
            }
        }
    }
}

@Composable
private fun Lyrics(state: DockState, size: Int, modifier: Modifier) = key(state.songId) {
    // The lines still to come take this color, dimmed.
    CompositionLocalProvider(LocalContentColor provides Color.White) { LyricsList(state, size, modifier) }
}

@Composable
private fun LyricsList(state: DockState, size: Int, modifier: Modifier) {
    SyncedLyricsList(
        lines = state.lines,
        listState = rememberLazyListState(),
        playbackPositionFlow = state.positions,
        lyricsSyncOffset = 0,
        isPlaying = state.playing,
        accentColor = Color.White,
        textStyle = TextStyle(fontFamily = DockHeavy, fontSize = size.sp, lineHeight = 1.14.em, letterSpacing = (-0.015).em),
        onLineClick = {},
        highlightZoneFraction = 0.3f,
        highlightOffsetDp = 32.dp,
        autoscrollAnimationSpec = spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessVeryLow),
        modifier = modifier.fadeEdges(0.16f),
        contentPadding = PaddingValues(vertical = 40.dp),
    )
}

/** The cover fills one side of the screen and melts into its own color. */
@Composable
private fun Poster(state: DockState) {
    val seconds = rememberSeconds()
    val ground = lerp(state.colors.base, state.colors.first, 0.35f)
    BoxWithConstraints(Modifier.fillMaxSize().background(ground).clipToBounds()) {
        val wide = maxWidth > maxHeight
        val side = if (wide) minOf(maxHeight, maxWidth * 0.62f) else minOf(maxWidth, maxHeight * 0.62f)
        DockArt(
            state.cover,
            Modifier
                .then(if (wide) Modifier.width(side).fillMaxHeight() else Modifier.fillMaxWidth().height(side))
                .graphicsLayer {
                    compositingStrategy = CompositingStrategy.Offscreen
                    // Never quite still, like a slow camera.
                    val move = sin(seconds() * 0.09f)
                    scaleX = 1.08f + 0.05f * move
                    scaleY = scaleX
                    translationY = size.height * 0.015f * sin(seconds() * 0.06f)
                }
                .drawWithContent {
                    drawContent()
                    drawRect(
                        if (wide) Brush.horizontalGradient(*MELT, endX = size.width * 0.95f)
                        else Brush.verticalGradient(*MELT, endY = size.height * 0.95f),
                        blendMode = BlendMode.DstIn,
                    )
                },
        )
        Column(
            Modifier
                .align(if (wide) Alignment.CenterEnd else Alignment.BottomStart)
                .then(
                    if (wide) Modifier.width(maxWidth - side * 0.86f).fillMaxHeight()
                    else Modifier.fillMaxWidth().height(maxHeight - side * 0.84f)
                )
                .padding(horizontal = if (wide) 40.dp else 28.dp, vertical = 40.dp),
            verticalArrangement = Arrangement.Bottom,
        ) {
            BasicText(clockText(state.minute), style = TextStyle(state.colors.accent, 15.sp, fontFamily = DockWide))
            Spacer(Modifier.height(10.dp))
            BigTitle(state, Color.White, Modifier.weight(1f, fill = false))
            Spacer(Modifier.height(22.dp))
            LyricLine(
                state,
                TextStyle(fontFamily = DockText, fontSize = if (wide) 26.sp else 23.sp, lineHeight = 1.2.em),
                lit = state.colors.accent,
                dim = state.colors.accent.copy(alpha = 0.32f),
                modifier = Modifier.fillMaxWidth().height(if (wide) 96.dp else 90.dp),
            )
        }
    }
}

/** From cover to nothing without a visible edge at either end. */
private val MELT = Array(13) { step ->
    val part = step / 12f
    val eased = part * part * part * (part * (part * 6f - 15f) + 10f)
    0.38f + 0.62f * part to Color.Black.copy(alpha = 1f - eased)
}

/** A record that comes out of its sleeve to play, and goes back in when paused. */
@Composable
private fun Turntable(state: DockState) {
    val out by animateFloatAsState(
        if (state.playing) 0.52f else 0.1f, spring(dampingRatio = 0.72f, stiffness = 60f), label = "record",
    )
    val playing by rememberUpdatedState(state.playing)
    val angle = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        var speed = 0f
        var last = withFrameMillis { it }
        while (true) withFrameMillis { now ->
            val passed = (now - last).coerceAtMost(64) / 1000f
            last = now
            // The platter takes a moment to get going, and to stop.
            speed += ((if (playing) 120f else 0f) - speed) * (passed * 1.6f).coerceAtMost(1f)
            angle.floatValue = (angle.floatValue + speed * passed) % 360f
        }
    }
    Box(
        Modifier.fillMaxSize().background(
            Brush.linearGradient(listOf(lerp(state.colors.first, state.colors.bold, 0.28f), state.colors.first, state.colors.second))
        )
    )
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) {
        val wide = maxWidth > maxHeight
        val side = if (wide) minOf(maxHeight * 0.68f, maxWidth * 0.36f) else maxWidth * 0.62f
        val sleeve: @Composable (Modifier) -> Unit = { modifier ->
            Box(modifier.size(side)) {
                Record(state, { angle.floatValue }, Modifier.size(side * 0.96f).align(Alignment.CenterStart).graphicsLayer { translationX = side.toPx() * out })
                DockArt(state.cover, Modifier.fillMaxSize().shadow(24.dp, RectangleShape))
            }
        }
        val words: @Composable ColumnScope.() -> Unit = {
            SongText(state, if (wide) 30 else 28, Color.White)
            if (state.lines.isNotEmpty()) Spacer(Modifier.height(24.dp))
            if (state.lines.isNotEmpty()) LyricLine(
                state,
                TextStyle(fontFamily = DockText, fontSize = if (wide) 25.sp else 23.sp, lineHeight = 1.22.em),
                lit = Color.White,
                dim = Color.White.copy(alpha = 0.34f),
                modifier = Modifier.fillMaxWidth().height(96.dp),
            )
        }
        if (wide) {
            sleeve(Modifier.align(Alignment.CenterStart).offset(x = 56.dp))
            Column(
                Modifier.align(Alignment.CenterEnd).width(maxWidth - side * 1.52f - 56.dp).padding(start = 36.dp, end = 40.dp),
                content = words,
            )
        } else {
            Column(Modifier.fillMaxSize().padding(horizontal = 28.dp), verticalArrangement = Arrangement.Center) {
                sleeve(Modifier)
                Spacer(Modifier.height(44.dp))
                words()
            }
        }
    }
}

@Composable
private fun Record(state: DockState, angle: () -> Float, modifier: Modifier) {
    Box(
        modifier
            .shadow(18.dp, CircleShape)
            .drawBehind {
                val radius = size.minDimension / 2f
                drawCircle(Color(0xFF0C0C0E), radius)
                for (ring in 0 until 26) {
                    val gap = if (ring % 9 == 8) 0.10f else 0.045f
                    drawCircle(Color.White.copy(alpha = gap), radius * (0.42f + ring * 0.0215f), style = Stroke(1f))
                }
                // The light stays where it is while the record turns.
                drawCircle(
                    Brush.sweepGradient(
                        0f to Color.Transparent, 0.08f to Color.White.copy(alpha = 0.16f), 0.17f to Color.Transparent,
                        0.5f to Color.Transparent, 0.58f to Color.White.copy(alpha = 0.12f), 0.67f to Color.Transparent,
                        1f to Color.Transparent,
                    ),
                    radius,
                )
                // Where the needle is: from the rim to the label as the song goes on.
                drawCircle(
                    state.colors.accent.copy(alpha = 0.75f),
                    radius * (0.95f - 0.5f * state.progress().coerceIn(0f, 1f)),
                    style = Stroke(1.5.dp.toPx()),
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        DockArt(state.cover, Modifier.fillMaxSize(0.36f).graphicsLayer { rotationZ = angle() }.clip(CircleShape))
        Box(Modifier.fillMaxSize(0.035f).background(Color(0xFF0C0C0E), CircleShape))
    }
}

/** Only the words, as large as they fit, on one flat color that changes with the lines. */
@Composable
private fun Stage(state: DockState) {
    val index = rememberLineIndex(state)
    // Two bright grounds and a dark one take turns, a few lines each.
    val dark = (index.coerceAtLeast(0) / 4) % 3 == 2
    val ground by animateColorAsState(
        when ((index.coerceAtLeast(0) / 4) % 3) {
            0 -> state.colors.bold
            1 -> lerp(state.colors.accent, Color.White, 0.35f)
            else -> state.colors.base
        },
        tween(900), label = "stage",
    )
    val ink by animateColorAsState(if (dark) state.colors.accent else state.colors.base, tween(900), label = "ink")
    BoxWithConstraints(Modifier.fillMaxSize().background(ground)) {
        val wide = maxWidth > maxHeight
        Column(Modifier.fillMaxSize().padding(horizontal = if (wide) 48.dp else 26.dp, vertical = if (wide) 32.dp else 60.dp)) {
            Row(Modifier.fillMaxWidth()) {
                BasicText(
                    if (state.title.isEmpty()) "" else "${state.title} — ${state.artist}",
                    Modifier.weight(1f).padding(end = 24.dp),
                    style = TextStyle(ink, 15.sp, fontFamily = DockWide),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                BasicText(clockText(state.minute), style = TextStyle(ink, 15.sp, fontFamily = DockWide))
            }
            LyricLine(
                state,
                TextStyle(fontFamily = DockHeavy, lineHeight = 0.98.em, letterSpacing = (-0.035).em),
                lit = ink,
                dim = ink.copy(alpha = 0.2f),
                modifier = Modifier.weight(1f).fillMaxWidth().padding(vertical = 16.dp),
                idle = state.title,
                maxLines = if (wide) 4 else 8,
                largest = if (wide) 132.sp else 92.sp,
            )
            Box(Modifier.fillMaxWidth().height(3.dp).drawBehind {
                drawRect(ink.copy(alpha = 0.18f))
                drawRect(ink, size = Size(size.width * state.progress().coerceIn(0f, 1f), size.height))
            })
        }
    }
}

/** Digits cut out of the cover, on black. Calm enough for a bedside table. */
@Composable
private fun NightClock(state: DockState) {
    val seconds = rememberSeconds()
    val (hours, minutes) = clockParts(state.minute)
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        val wide = maxWidth > maxHeight
        val tall = maxHeight
        val across = maxWidth
        Column(
            Modifier.fillMaxSize().padding(horizontal = if (wide) 48.dp else 20.dp, vertical = if (wide) 28.dp else 56.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen },
                contentAlignment = Alignment.Center,
            ) {
                if (wide) {
                    Digits("$hours:$minutes", tall * 0.74f)
                } else {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        val high = minOf(across * 0.72f, tall * 0.36f)
                        Digits(hours.padStart(2, '0'), high)
                        Digits(minutes, high)
                    }
                }
                Box(
                    Modifier.matchParentSize().graphicsLayer {
                        blendMode = BlendMode.SrcIn
                        compositingStrategy = CompositingStrategy.Offscreen
                        clip = true
                    }
                ) {
                    DockArt(
                        state.cover,
                        Modifier.fillMaxSize().graphicsLayer {
                            scaleX = 1.3f
                            scaleY = 1.3f
                            translationX = size.width * 0.12f * sin(seconds() * 0.10f)
                            translationY = size.height * 0.12f * sin(seconds() * 0.13f + 1f)
                        },
                    )
                }
            }
            if (state.title.isNotEmpty()) {
                BasicText(
                    "${state.title} — ${state.artist}",
                    style = TextStyle(state.colors.accent.copy(alpha = 0.8f), 16.sp, fontFamily = DockWide, textAlign = TextAlign.Center),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(10.dp))
                LyricLine(
                    state,
                    TextStyle(fontFamily = DockText, fontSize = 20.sp, lineHeight = 1.2.em, textAlign = TextAlign.Center),
                    lit = Color.White.copy(alpha = 0.72f),
                    dim = Color.White.copy(alpha = 0.26f),
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    maxLines = 2,
                )
            }
        }
    }
}

@Composable
private fun Digits(text: String, high: Dp) {
    AnimatedContent(
        text,
        transitionSpec = {
            (slideInVertically(spring(0.85f, Spring.StiffnessLow)) { it / 2 } + fadeIn(tween(500))) togetherWith
                (slideOutVertically(tween(500)) { -it / 2 } + fadeOut(tween(350)))
        },
        label = "digits",
    ) { shown ->
        BasicText(
            shown,
            Modifier.height(high),
            style = TextStyle(Color.White, fontFamily = DockDigits, letterSpacing = (-0.025).em, lineHeight = 0.9.em, textAlign = TextAlign.Center),
            maxLines = 1,
            softWrap = false,
            autoSize = TextAutoSize.StepBased(minFontSize = 40.sp, maxFontSize = 420.sp, stepSize = 2.sp),
        )
    }
}

private val DockDigits = dockFont(weight = 900, width = 118)

@Composable
private fun ColumnScope.SongText(state: DockState, size: Int, color: Color) {
    BasicText(
        state.title,
        style = TextStyle(color, size.sp, fontFamily = DockHeavy, lineHeight = 1.08.em, letterSpacing = (-0.015).em),
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
    Spacer(Modifier.height(4.dp))
    BasicText(
        state.artist,
        style = TextStyle(color.copy(alpha = 0.66f), (size * 0.62f).sp, fontFamily = DockText),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun BigTitle(state: DockState, color: Color, modifier: Modifier) {
    Column(modifier) {
        AnimatedContent(
            state.title,
            Modifier.weight(1f, fill = false),
            transitionSpec = {
                (slideInVertically(spring(0.8f, Spring.StiffnessLow)) { it / 3 } + fadeIn(tween(450))) togetherWith fadeOut(tween(250))
            },
            label = "title",
        ) { title ->
            val style = TextStyle(color, fontFamily = DockHeavy, lineHeight = 0.98.em, letterSpacing = (-0.03).em)
            BasicText(
                title,
                style = style,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
                autoSize = rememberWholeWordSize(title, style, 72.sp),
            )
        }
        Spacer(Modifier.height(10.dp))
        BasicText(
            state.artist,
            style = TextStyle(color.copy(alpha = 0.7f), 20.sp, fontFamily = DockText),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun Modifier.fadeEdges(part: Float): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        drawRect(
            Brush.verticalGradient(0f to Color.Transparent, part to Color.Black, 1f - part to Color.Black, 1f to Color.Transparent),
            topLeft = Offset.Zero,
            blendMode = BlendMode.DstIn,
        )
    }
