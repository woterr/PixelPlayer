package com.theveloper.pixelplay.data.preferences

import kotlin.math.roundToInt

enum class MotionStyle { CALM, EXPRESSIVE, BOUNCY }

/** The cut of small covers in lists. */
enum class CoverShape { DEFAULT, CIRCLE, SQUARE, COOKIE, CLOVER, FLOWER, SUNNY, PUFFY, GEM, HEART }

/**
 * Everything the theme studio changes. The defaults look like the app without a studio.
 *
 * [encode] is both how themes are stored and what a shared theme's link carries. Codes come
 * from other people, so [decode] keeps every value inside the range the studio offers.
 */
data class DesignTheme(
    /** ARGB, or null for the colors Android takes from the wallpaper. */
    val seed: Int? = null,
    val palette: AlbumArtPaletteStyle = AlbumArtPaletteStyle.default,
    /** 0 normal to 1 highest. */
    val contrast: Float = 0f,
    val pureBlack: Boolean = false,
    /** Multiplies every corner radius: 0 sharp, 1 as designed, 2 very round. */
    val corners: Float = 1f,
    val motion: MotionStyle = MotionStyle.EXPRESSIVE,
    /** Added to the weight of every text style. */
    val fontWeight: Int = 0,
    /** Percent of the normal letter width. */
    val fontWidth: Int = 100,
    /** 0 straight to 100 round letter ends. */
    val fontRoundness: Int = 100,
    val cover: CoverShape = CoverShape.DEFAULT,
) {
    /** True when Android's own wallpaper colors can be used as they are. */
    val usesSystemColors: Boolean
        get() = seed == null && palette == AlbumArtPaletteStyle.default && contrast == 0f

    fun encode(): String = listOf(
        VERSION,
        seed?.let { "%06x".format(it and 0xFFFFFF) } ?: "-",
        palette.storageKey,
        (contrast * 100).roundToInt(),
        if (pureBlack) 1 else 0,
        (corners * 100).roundToInt(),
        motion.name.lowercase(),
        fontWeight,
        fontWidth,
        fontRoundness,
        cover.name.lowercase(),
    ).joinToString(SEPARATOR)

    companion object {
        const val CONTRAST_STEPS = 4
        val CORNERS = 0f..2f
        val WEIGHT = -200..300
        val WIDTH = 75..130
        val ROUNDNESS = 0..100
        private const val VERSION = "1"
        private const val SEPARATOR = "~"

        fun decode(code: String?): DesignTheme? {
            val parts = code?.trim()?.split(SEPARATOR) ?: return null
            if (parts.size != 11 || parts[0] != VERSION) return null
            fun number(index: Int) = parts[index].toIntOrNull()
            return DesignTheme(
                seed = when (val hex = parts[1]) {
                    "-" -> null
                    else -> hex.takeIf { it.length == 6 }?.toIntOrNull(16)?.or(0xFF shl 24) ?: return null
                },
                palette = AlbumArtPaletteStyle.entries.find { it.storageKey == parts[2] } ?: return null,
                contrast = steppedContrast((number(3) ?: return null) / 100f),
                pureBlack = parts[4] == "1",
                corners = ((number(5) ?: return null) / 100f).coerceIn(CORNERS),
                motion = MotionStyle.entries.find { it.name.equals(parts[6], ignoreCase = true) } ?: return null,
                fontWeight = (number(7) ?: return null).coerceIn(WEIGHT),
                fontWidth = (number(8) ?: return null).coerceIn(WIDTH),
                fontRoundness = (number(9) ?: return null).coerceIn(ROUNDNESS),
                cover = CoverShape.entries.find { it.name.equals(parts[10], ignoreCase = true) } ?: return null,
            )
        }

        /** Album colors are stored per contrast, so only a few values exist. */
        fun steppedContrast(value: Float): Float =
            (value.coerceIn(0f, 1f) * CONTRAST_STEPS).roundToInt() / CONTRAST_STEPS.toFloat()
    }
}

data class ThemePreset(val name: String, val theme: DesignTheme)
