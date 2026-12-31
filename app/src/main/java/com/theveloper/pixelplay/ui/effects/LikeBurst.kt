package com.theveloper.pixelplay.ui.effects

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.SideEffect
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.data.preferences.DesignEffect
import com.theveloper.pixelplay.ui.theme.AppDesign
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Little hearts that fly out of a like button. Call [fire] from the tap, so opening a liked song stays calm. */
@Stable
class LikeBurst internal constructor(private val scope: CoroutineScope) {
    // Player colors fade between songs, so they can change while the hearts fly.
    internal var colors = listOf(Color.Red)
    internal val progress = Animatable(1f)

    fun fire() {
        if (!AppDesign.has(DesignEffect.LIKE_BURST)) return
        scope.launch {
            progress.snapTo(0f)
            progress.animateTo(1f, tween(durationMillis = 900, easing = LinearOutSlowInEasing))
        }
    }
}

@Composable
fun rememberLikeBurst(scheme: ColorScheme = MaterialTheme.colorScheme): LikeBurst {
    val scope = rememberCoroutineScope()
    val colors = listOf(scheme.primary, scheme.tertiary, scheme.secondary)
    return remember(scope) { LikeBurst(scope) }.also { burst -> SideEffect { burst.colors = colors } }
}

/**
 * Draws [burst] over and around this element, [centerX] of the way across it. Put it outside
 * any clip, or the hearts are cut off at the button's edge.
 */
fun Modifier.likeBurst(burst: LikeBurst, centerX: Float = 0.5f): Modifier = drawWithContent {
    drawContent()
    val progress = burst.progress.value
    if (progress >= 1f) return@drawWithContent
    val center = Offset(size.width * centerX, size.height / 2)
    val reach = 64.dp.toPx()
    val fade = (1f - progress) * 3f
    drawCircle(
        color = burst.colors[0].copy(alpha = (0.5f * fade).coerceIn(0f, 1f)),
        radius = reach * 0.7f * progress,
        center = center,
        style = Stroke(width = 6.dp.toPx() * (1f - progress)),
    )
    repeat(HEARTS) { index ->
        val angle = 2 * PI * index / HEARTS - PI / 2
        val distance = reach * progress * if (index % 2 == 0) 1f else 0.7f
        val heart = 18.dp.toPx() * (1f - progress * 0.5f) * if (index % 2 == 0) 1f else 0.7f
        translate(
            left = center.x + (cos(angle) * distance).toFloat() - heart / 2,
            top = center.y + (sin(angle) * distance).toFloat() - heart / 2,
        ) {
            rotate(degrees = (index % 3 - 1) * 24f * progress, pivot = Offset(heart / 2, heart / 2)) {
                scale(scale = heart, pivot = Offset.Zero) {
                    drawPath(HEART, burst.colors[index % burst.colors.size].copy(alpha = fade.coerceIn(0f, 1f)))
                }
            }
        }
    }
}

private const val HEARTS = 9

/** In a unit box. */
private val HEART = Path().apply {
    moveTo(0.5f, 0.95f)
    cubicTo(0.1f, 0.65f, 0f, 0.45f, 0f, 0.3f)
    cubicTo(0f, 0.1f, 0.15f, 0.03f, 0.27f, 0.03f)
    cubicTo(0.38f, 0.03f, 0.47f, 0.1f, 0.5f, 0.2f)
    cubicTo(0.53f, 0.1f, 0.62f, 0.03f, 0.73f, 0.03f)
    cubicTo(0.85f, 0.03f, 1f, 0.1f, 1f, 0.3f)
    cubicTo(1f, 0.45f, 0.9f, 0.65f, 0.5f, 0.95f)
    close()
}
