package com.theveloper.pixelplay.dock

import android.graphics.RuntimeShader
import android.os.Build
import android.text.format.DateFormat
import androidx.annotation.RequiresApi
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.modifiers.TextAutoSizeLayoutScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.model.SyncedLine
import java.util.Date
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.flow.StateFlow

/** What every dock design draws. [position] and [progress] change on each frame: read them only while drawing. */
@Stable
internal class DockState(
    val songId: String?,
    val title: String,
    val artist: String,
    val lines: List<SyncedLine>,
    val playing: Boolean,
    val minute: Int,
    val cover: DockCover,
    val colors: DockColors,
    val position: () -> Long,
    val progress: () -> Float,
    /** The same position as a flow, for the lyrics list. */
    val positions: StateFlow<Long>,
)

@OptIn(ExperimentalTextApi::class)
internal fun dockFont(weight: Int, width: Int = 100, roundness: Int = 0) = FontFamily(
    Font(
        R.font.gflex_variable,
        variationSettings = FontVariation.Settings(
            FontVariation.weight(weight),
            FontVariation.width(width.toFloat()),
            FontVariation.Setting("ROND", roundness.toFloat()),
        ),
    )
)

internal val DockHeavy = dockFont(weight = 820, width = 112)
internal val DockWide = dockFont(weight = 640, width = 124)
internal val DockText = dockFont(weight = 520, width = 104)

/** The player reports four times a second. This fills the gaps, so karaoke does not step. */
@Composable
internal fun rememberSmoothPosition(positions: StateFlow<Long>, playing: Boolean): () -> Long {
    val shown = remember { mutableLongStateOf(positions.value) }
    LaunchedEffect(positions, playing) {
        var reported = positions.value
        var reportedAt = withFrameMillis { it }
        while (true) {
            withFrameMillis { now ->
                if (positions.value != reported) {
                    reported = positions.value
                    reportedAt = now
                }
                shown.longValue = if (playing) reported + (now - reportedAt).coerceAtMost(1_000L) else reported
            }
        }
    }
    return remember { { shown.longValue } }
}

/** Seconds since the design appeared. Read only while drawing. */
@Composable
internal fun rememberSeconds(): () -> Float {
    val seconds = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        val start = withFrameMillis { it }
        while (true) withFrameMillis { seconds.floatValue = (it - start) / 1000f }
    }
    return remember { { seconds.floatValue } }
}

/** The cover's colors flowing into each other. */
@Composable
internal fun FlowingColors(colors: DockColors, modifier: Modifier = Modifier) {
    val seconds = rememberSeconds()
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val shader = remember { FlowShader() }
        Box(modifier.fillMaxSize().drawBehind { drawRect(shader.brush(size.width, size.height, seconds(), colors)) })
    } else {
        Box(
            modifier.fillMaxSize().background(colors.second).drawBehind {
                val t = seconds() * 0.12f
                val reach = size.maxDimension * 0.75f
                fun blob(color: Color, x: Float, y: Float) = drawRect(
                    Brush.radialGradient(
                        listOf(color, color.copy(alpha = 0f)),
                        Offset(size.width * (0.5f + 0.45f * x), size.height * (0.5f + 0.45f * y)),
                        reach,
                    )
                )
                blob(colors.first, sin(t), cos(t * 0.8f))
                blob(colors.third, cos(t * 0.7f + 2f), sin(t * 1.1f + 1f))
                blob(colors.base, sin(t * 0.6f + 4f), cos(t * 0.9f + 3f))
            }
        )
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class FlowShader {
    private val shader = RuntimeShader(FLOW)

    fun brush(width: Float, height: Float, seconds: Float, colors: DockColors): Brush {
        shader.setFloatUniform("size", width, height)
        shader.setFloatUniform("t", seconds)
        shader.setColorUniform("a", colors.first.toArgb())
        shader.setColorUniform("b", colors.second.toArgb())
        shader.setColorUniform("c", colors.third.toArgb())
        shader.setColorUniform("d", colors.base.toArgb())
        // A new brush each time, as an equal one would not be drawn again.
        return ShaderBrush(shader)
    }
}

// Waves that bend each other. The grain hides the bands a dark gradient has.
private const val FLOW = """
uniform float2 size;
uniform float t;
layout(color) uniform half4 a;
layout(color) uniform half4 b;
layout(color) uniform half4 c;
layout(color) uniform half4 d;

half4 main(float2 p) {
    float2 q = p / max(size.x, size.y) * 2.6;
    float s = t * 0.16;
    q += 0.55 * sin(q.yx * 1.3 + float2(s, -s * 0.8));
    q += 0.40 * sin(q.yx * 1.9 + float2(-s * 1.2, s * 0.7) + 1.7);
    q += 0.22 * sin(q.yx * 3.1 + float2(s * 0.9, s * 1.3) + 4.1);
    float m1 = 0.5 + 0.5 * sin(q.x * 1.5 + s * 0.6);
    float m2 = 0.5 + 0.5 * cos(q.y * 1.7 - s * 0.5);
    float m3 = 0.5 + 0.5 * sin((q.x - q.y) * 1.3 + s * 0.4);
    half4 color = mix(a, b, smoothstep(0.1, 0.9, m1));
    color = mix(color, c, smoothstep(0.35, 1.0, m2) * 0.85);
    color = mix(color, d, smoothstep(0.45, 1.0, m3) * 0.75);
    float grain = fract(sin(dot(p, float2(12.9898, 78.233))) * 43758.5453) - 0.5;
    return half4(color.rgb + half(grain * 0.018), 1.0);
}
"""

/** The cover, edges and all. Songs fade into each other. */
@Composable
internal fun DockArt(cover: DockCover, modifier: Modifier = Modifier) {
    Crossfade(cover, modifier, tween(1_100, easing = FastOutSlowInEasing), label = "dockArt") { shown ->
        val image = shown.image
        if (image != null) {
            Image(image, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(shown.colors.third, shown.colors.second))))
        }
    }
}

/** The line being sung, or -1 before the first. */
@Composable
internal fun rememberLineIndex(state: DockState): Int {
    val current by rememberUpdatedState(state)
    val index by remember { derivedStateOf { lineAt(current.lines, current.position()) } }
    return index
}

internal fun lineAt(lines: List<SyncedLine>, position: Long): Int = lines.indexOfLast { it.time <= position }

/** How many characters of [line] have been sung. Without word times that is all of them. */
internal fun sungCharacters(line: SyncedLine, nextLineAt: Int?, position: Long): Float {
    val words = line.words
    if (words.isNullOrEmpty()) return line.line.length.toFloat()
    var sung = 0f
    var from = 0
    words.forEachIndexed { index, word ->
        if (position < word.time) return sung
        val text = word.word.trim()
        val start = line.line.indexOf(text, from).takeIf { it >= 0 } ?: from
        val end = (start + text.length).coerceAtMost(line.line.length)
        val until = when {
            word.durationMs > 0 -> word.time + word.durationMs
            else -> words.getOrNull(index + 1)?.time ?: minOf(nextLineAt ?: Int.MAX_VALUE, word.time + 800)
        }
        val part = ((position - word.time).toFloat() / (until - word.time).coerceAtLeast(1)).coerceIn(0f, 1f)
        sung = start + (end - start) * part
        from = end
    }
    return sung
}

/**
 * One lyric line that fills with [lit] as it is sung and gives way to the next one.
 * Before the first line, and for songs without lyrics, it shows [idle].
 */
@Composable
internal fun LyricLine(
    state: DockState,
    style: TextStyle,
    lit: Color,
    dim: Color,
    modifier: Modifier = Modifier,
    idle: String = "",
    maxLines: Int = 3,
    /** Fill the space with text up to this size. */
    largest: TextUnit? = null,
) {
    val index = rememberLineIndex(state)
    AnimatedContent(
        targetState = Triple(state.songId, index, state.lines.getOrNull(index)),
        modifier = modifier,
        contentKey = { it.first to it.second },
        transitionSpec = {
            val rise = spring<IntOffset>(dampingRatio = 0.82f, stiffness = Spring.StiffnessLow)
            (slideInVertically(rise) { it / 3 } + fadeIn(tween(380, 60)) + scaleIn(spring(0.8f, Spring.StiffnessLow), 0.94f)) togetherWith
                (slideOutVertically(tween(420)) { -it / 4 } + fadeOut(tween(260)))
        },
        label = "lyricLine",
    ) { (_, shownIndex, line) ->
        var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
        val next = state.lines.getOrNull(shownIndex + 1)?.time
        val words = line?.line?.ifBlank { "♪" } ?: idle
        BasicText(
            text = words,
            style = style.copy(color = if (line == null) lit else dim),
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            autoSize = largest?.let { rememberWholeWordSize(words, style, it) },
            onTextLayout = { layout = it },
            modifier = Modifier.drawWithContent {
                drawContent()
                val text = layout ?: return@drawWithContent
                if (line == null) return@drawWithContent
                val sung = if (line.line.isBlank()) 1f else sungCharacters(line, next, state.position())
                sungParts(text, sung).forEach { part ->
                    clipRect(part.left, part.top, part.right, part.bottom) { drawText(text, color = lit) }
                }
            },
        )
    }
}

/** Text as large as fits, but never so large that its longest word is broken in two. */
@Composable
internal fun rememberWholeWordSize(text: String, style: TextStyle, largest: TextUnit): TextAutoSize {
    val measurer = rememberTextMeasurer()
    return remember(text, style, largest) { WholeWordSize(measurer, text, style, largest) }
}

private data class WholeWordSize(
    private val measurer: TextMeasurer,
    private val content: String,
    private val style: TextStyle,
    private val largest: TextUnit,
) : TextAutoSize {
    override fun TextAutoSizeLayoutScope.getFontSize(constraints: Constraints, text: AnnotatedString): TextUnit {
        val widest = content.split(' ').maxOfOrNull {
            measurer.measure(it, style.copy(fontSize = PROBE.sp), softWrap = false, density = this).size.width
        } ?: 0
        val limit = if (widest == 0) largest.value else constraints.maxWidth * 0.98f / widest * PROBE
        var size = minOf(largest.value, limit)
        while (size > SMALLEST) {
            val result = performLayout(constraints, text, size.sp)
            if (!result.didOverflowHeight && !result.didOverflowWidth && !result.isLineEllipsized(result.lineCount - 1)) break
            size *= 0.92f
        }
        return size.coerceAtLeast(SMALLEST).sp
    }

    private companion object {
        const val PROBE = 100f
        const val SMALLEST = 16f
    }
}

/** The boxes, one for each row of [text], that hold its first [characters]. */
private fun sungParts(text: TextLayoutResult, characters: Float): List<Rect> {
    val length = text.layoutInput.text.length
    val whole = characters.toInt().coerceIn(0, length)
    val rows = mutableListOf<Rect>()
    for (row in 0 until text.lineCount) {
        val start = text.getLineStart(row)
        if (start > whole || (start == whole && characters <= start)) break
        val end = text.getLineEnd(row, visibleEnd = true)
        val right = if (whole >= end) {
            text.getLineRight(row)
        } else {
            val box = text.getBoundingBox(whole)
            box.left + box.width * (characters - whole)
        }
        rows += Rect(text.getLineLeft(row) - 8f, text.getLineTop(row), right, text.getLineBottom(row))
    }
    return rows
}

@Composable
internal fun clockText(minute: Int): String {
    val context = LocalContext.current
    return remember(minute) { DateFormat.getTimeFormat(context).format(Date()) }
}

/** Hours and minutes, for a clock that draws them apart. */
@Composable
internal fun clockParts(minute: Int): Pair<String, String> {
    val context = LocalContext.current
    return remember(minute) {
        val now = Date()
        val hours = if (DateFormat.is24HourFormat(context)) "HH" else "h"
        DateFormat.format(hours, now).toString() to DateFormat.format("mm", now).toString()
    }
}
