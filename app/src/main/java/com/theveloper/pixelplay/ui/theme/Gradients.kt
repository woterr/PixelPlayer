package com.theveloper.pixelplay.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

/**
 * Single place for the app's gradients. New screens should read these roles
 * instead of hand-rolling `Brush.verticalGradient(...)` with ad-hoc colors.
 */
data class AppGradients(
    val hero: Brush,
    val screenTop: Brush,
    val card: Brush,
    val sheet: Brush,
    val shimmer: Brush,
)

private val EmptyGradients = AppGradients(
    hero = Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent)),
    screenTop = Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent)),
    card = Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent)),
    sheet = Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent)),
    shimmer = Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent)),
)

val LocalAppGradients = staticCompositionLocalOf { EmptyGradients }

@Composable
fun rememberAppGradients(): AppGradients {
    val colors = MaterialTheme.colorScheme
    return AppGradients(
        hero = Brush.verticalGradient(
            listOf(
                colors.primary.copy(alpha = 0.26f),
                colors.tertiary.copy(alpha = 0.12f),
                colors.surface,
            )
        ),
        screenTop = Brush.verticalGradient(
            listOf(colors.surfaceContainerHigh, colors.surface)
        ),
        card = Brush.linearGradient(
            listOf(colors.surfaceContainerHigh, colors.surfaceContainerLow)
        ),
        sheet = Brush.verticalGradient(
            listOf(colors.surfaceContainerLow, colors.surface)
        ),
        shimmer = Brush.linearGradient(
            listOf(
                colors.surfaceContainerHigh,
                colors.surfaceContainerHighest,
                colors.surfaceContainerHigh,
            )
        ),
    )
}
