package com.theveloper.pixelplay.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.theveloper.pixelplay.data.preferences.DesignEffect
import com.theveloper.pixelplay.data.preferences.DesignTheme
import com.theveloper.pixelplay.presentation.viewmodel.ColorSchemePair
import androidx.core.graphics.ColorUtils

val LocalPixelPlayDarkTheme = staticCompositionLocalOf { false }
val LocalShowScrollbar = staticCompositionLocalOf { true }

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Suppress("DEPRECATION")
@Composable
fun PixelPlayStatusBarStyle(
    color: Color,
    useDarkIcons: Boolean = ColorUtils.calculateLuminance(color.toArgb()) > 0.55,
    navigationColor: Color? = null,
    useDarkNavigationIcons: Boolean = navigationColor
        ?.let { ColorUtils.calculateLuminance(it.toArgb()) > 0.55 }
        ?: useDarkIcons
) {
    val view = LocalView.current
    if (view.isInEditMode) return

    val updateNavigationBar = navigationColor != null
    SideEffect {
        val window = view.context.findActivity()?.window ?: return@SideEffect
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isStatusBarContrastEnforced = false
        }

        WindowCompat.getInsetsController(window, view).run {
            isAppearanceLightStatusBars = useDarkIcons

            if (updateNavigationBar) {
                window.navigationBarColor = android.graphics.Color.TRANSPARENT
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    window.isNavigationBarContrastEnforced = false
                }
                isAppearanceLightNavigationBars = useDarkNavigationIcons
            }
        }
    }
}

val DarkColorScheme = darkColorScheme(
    primary = PixelPlayPurplePrimary,
    secondary = PixelPlayPink,
    tertiary = PixelPlayOrange,
    background = PixelPlayPurpleDark,
    surface = PixelPlaySurface,
    onPrimary = PixelPlayWhite,
    onSecondary = PixelPlayWhite,
    onTertiary = PixelPlayWhite,
    onBackground = PixelPlayWhite,
    onSurface = PixelPlayLightPurple, // Texto sobre superficies
    error = Color(0xFFFF5252),
    onError = PixelPlayWhite
)

val LightColorScheme = lightColorScheme(
    primary = LightPrimary,
    onPrimary = PixelPlayWhite,
    primaryContainer = LightPrimaryContainer,
    onPrimaryContainer = LightOnPrimaryContainer,
    secondary = PixelPlayPink,
    onSecondary = PixelPlayWhite,
    secondaryContainer = PixelPlayPink.copy(alpha = 0.15f),
    onSecondaryContainer = PixelPlayPink.copy(alpha = 0.85f),
    tertiary = PixelPlayOrange,
    onTertiary = PixelPlayBlack,
    background = LightBackground,
    onBackground = LightOnSurface,
    surface = LightSurface,
    onSurface = LightOnSurface,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightOnSurfaceVariant,
    outline = LightOutline,
    outlineVariant = LightOutline.copy(alpha = 0.6f),
    surfaceTint = LightPrimary,
    error = Color(0xFFD32F2F),
    onError = PixelPlayWhite
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PixelPlayTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    colorSchemePairOverride: ColorSchemePair? = null,
    content: @Composable () -> Unit
) {
    val design = AppDesign.design
    val finalColorScheme = if (colorSchemePairOverride != null) {
        if (darkTheme) colorSchemePairOverride.dark else colorSchemePairOverride.light
    } else {
        rememberColorScheme(design.theme, darkTheme)
    }
    val font = GoogleSansRounded
    val boldHeadings = design.has(DesignEffect.BOLD_HEADINGS)

    PixelPlayStatusBarStyle(
        color = finalColorScheme.background,
        navigationColor = finalColorScheme.background
    )

    CompositionLocalProvider(LocalPixelPlayDarkTheme provides darkTheme) {
        MaterialTheme(
            colorScheme = finalColorScheme,
            motionScheme = remember(design.theme.motion) { motionScheme(design.theme.motion) },
            typography = remember(font, boldHeadings) { appTypography(font, boldHeadings) },
            shapes = remember(design.theme.corners) { appShapes() },
        ) {
            CompositionLocalProvider(LocalAppGradients provides rememberAppGradients()) {
                content()
            }
        }
    }
}

/** The app's colors for [theme]: Android's wallpaper colors unless the theme asks for others. */
@Composable
fun rememberColorScheme(theme: DesignTheme, darkTheme: Boolean): ColorScheme {
    val context = LocalContext.current
    val system = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            // Some phones claim dynamic colors and then fail to give them.
            runCatching {
                if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            }.getOrNull()
        else -> null
    } ?: if (darkTheme) DarkColorScheme else LightColorScheme
    return remember(system, theme.seed, theme.palette, theme.contrast, theme.pureBlack, darkTheme) {
        val scheme = if (theme.usesSystemColors) system else {
            val pair = generateColorSchemeFromSeed(
                seedColor = theme.seed?.let(::Color) ?: system.primary,
                paletteStyle = theme.palette,
                contrast = theme.contrast,
            )
            if (darkTheme) pair.dark else pair.light
        }
        if (theme.pureBlack && darkTheme) scheme.onPureBlack() else scheme
    }
}

/** Black behind everything, with cards still a little lighter so they can be told apart. */
fun ColorScheme.onPureBlack(): ColorScheme {
    fun Color.darker(fraction: Float) = lerp(this, Color.Black, fraction)
    return copy(
        background = Color.Black,
        surface = Color.Black,
        surfaceDim = Color.Black,
        surfaceContainerLowest = Color.Black,
        surfaceContainerLow = surfaceContainerLow.darker(0.6f),
        surfaceContainer = surfaceContainer.darker(0.5f),
        surfaceContainerHigh = surfaceContainerHigh.darker(0.4f),
        surfaceContainerHighest = surfaceContainerHighest.darker(0.3f),
    )
}

/** Pages colored by a cover keep the pure black setting. */
@Composable
fun ColorScheme.withPureBlack(): ColorScheme {
    val on = AppDesign.theme.pureBlack && LocalPixelPlayDarkTheme.current
    return remember(this, on) { if (on) onPureBlack() else this }
}
