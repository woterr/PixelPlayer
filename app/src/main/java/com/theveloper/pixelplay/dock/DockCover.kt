package com.theveloper.pixelplay.dock

import android.graphics.Bitmap
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.drawable.toBitmap
import androidx.palette.graphics.Palette
import coil.imageLoader
import coil.request.ImageRequest
import kotlin.math.abs
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Colors that are in the cover, not a theme made from it. */
@Immutable
internal data class DockColors(
    /** Nearly black, for text on [bold] and as the ground of dark designs. */
    val base: Color = Color(0xFF14121A),
    /** The cover's three main colors, dark enough for white text. */
    val first: Color = Color(0xFF3A3350),
    val second: Color = Color(0xFF23405A),
    val third: Color = Color(0xFF54324A),
    /** The liveliest color, light enough for text on [base]. */
    val accent: Color = Color(0xFFD9CCFF),
    /** The liveliest color as a flat ground for text in [base]. */
    val bold: Color = Color(0xFFB9A5F5),
)

@Immutable
internal class DockCover(val image: ImageBitmap? = null, val colors: DockColors = DockColors())

/** Keeps the last cover until the next one is there, so nothing flashes between songs. */
@Composable
internal fun rememberDockCover(uri: String?): DockCover {
    val context = LocalContext.current
    var cover by remember { mutableStateOf(DockCover()) }
    LaunchedEffect(uri) {
        val request = ImageRequest.Builder(context).data(uri).size(1080).allowHardware(false).build()
        val bitmap = uri?.let { context.imageLoader.execute(request).drawable?.toBitmap() }
        cover = withContext(Dispatchers.Default) {
            if (bitmap == null) DockCover() else DockCover(bitmap.asImageBitmap(), dockColors(bitmap))
        }
    }
    return cover
}

@Composable
internal fun DockColors.animated(): DockColors {
    @Composable
    fun Color.fading() = animateColorAsState(this, tween(1_600), label = "dockColor").value
    return DockColors(base.fading(), first.fading(), second.fading(), third.fading(), accent.fading(), bold.fading())
}

internal fun dockColors(bitmap: Bitmap): DockColors {
    val swatches = Palette.from(bitmap).maximumColorCount(20).clearFilters().generate().swatches
    if (swatches.isEmpty()) return DockColors()
    val total = swatches.sumOf { it.population }.toFloat()

    val main = swatches.maxBy { it.population * (0.35f + it.hsl[1]) }
    val picked = mutableListOf(main)
    // The next ones have to be there in the cover, and look different from those before.
    repeat(2) {
        swatches.filter { it !in picked }.maxByOrNull { next ->
            val share = (next.population / total).coerceAtMost(0.15f) + 0.01f
            share * picked.minOf { distance(it.hsl, next.hsl) }
        }?.let(picked::add)
    }
    while (picked.size < 3) picked += main
    val lively = swatches.filter { it.population / total > 0.01f }
        .maxByOrNull { it.hsl[1] * (1f - abs(it.hsl[2] - 0.55f)) } ?: main

    return DockColors(
        base = main.hsl.tone(0.07f, 0.09f, saturation = 0.45f),
        first = main.hsl.tone(0.20f, 0.36f),
        second = picked[1].hsl.tone(0.14f, 0.34f),
        third = picked[2].hsl.tone(0.22f, 0.42f),
        accent = lively.hsl.tone(0.76f, 0.86f),
        bold = lively.hsl.tone(0.58f, 0.70f),
    )
}

private fun distance(a: FloatArray, b: FloatArray): Float {
    val hue = abs(a[0] - b[0]).let { min(it, 360f - it) } / 180f
    // Hue says little about a color that is almost gray.
    return hue * min(a[1], b[1]) * 2f + abs(a[1] - b[1]) * 0.5f + abs(a[2] - b[2])
}

private fun FloatArray.tone(darkest: Float, lightest: Float, saturation: Float = 1f): Color {
    val lightness = this[2].coerceIn(darkest, lightest)
    return Color(ColorUtils.HSLToColor(floatArrayOf(this[0], tonedSaturation(this[1], this[2], lightness).coerceAtMost(saturation), lightness)))
}

/**
 * The saturation that keeps a color as vivid at another lightness. HSL calls pale cream fully
 * saturated, and with only its lightness lowered it would turn into mustard.
 */
internal fun tonedSaturation(saturation: Float, from: Float, to: Float): Float {
    if (from == to) return saturation
    val vividness = saturation * (1f - abs(2f * from - 1f))
    return (VIVID * vividness / (1f - abs(2f * to - 1f)).coerceAtLeast(0.01f)).coerceIn(0f, 1f)
}

/** A bit more than the cover has, as it fills the whole screen without any detail. */
private const val VIVID = 1.3f
