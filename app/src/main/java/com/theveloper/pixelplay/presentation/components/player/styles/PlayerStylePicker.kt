package com.theveloper.pixelplay.presentation.components.player.styles

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import com.theveloper.pixelplay.ui.theme.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.toPath
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.preferences.PlayerStyle

@Composable
fun playerStyleName(style: PlayerStyle): String = stringResource(
    when (style) {
        PlayerStyle.CLASSIC -> R.string.player_style_classic
        PlayerStyle.EDITORIAL -> R.string.player_style_editorial
        PlayerStyle.GESTURE -> R.string.player_style_gesture
        PlayerStyle.CANVAS -> R.string.player_style_canvas
        PlayerStyle.BENTO -> R.string.player_style_bento
        PlayerStyle.STICKER -> R.string.player_style_sticker
        PlayerStyle.MORPH -> R.string.player_style_morph
        PlayerStyle.DIAL -> R.string.player_style_dial
        PlayerStyle.HERO -> R.string.player_style_hero
    }
)

@Composable
private fun playerStyleDescription(style: PlayerStyle): String = stringResource(
    when (style) {
        PlayerStyle.CLASSIC -> R.string.player_style_classic_desc
        PlayerStyle.EDITORIAL -> R.string.player_style_editorial_desc
        PlayerStyle.GESTURE -> R.string.player_style_gesture_desc
        PlayerStyle.CANVAS -> R.string.player_style_canvas_desc
        PlayerStyle.BENTO -> R.string.player_style_bento_desc
        PlayerStyle.STICKER -> R.string.player_style_sticker_desc
        PlayerStyle.MORPH -> R.string.player_style_morph_desc
        PlayerStyle.DIAL -> R.string.player_style_dial_desc
        PlayerStyle.HERO -> R.string.player_style_hero_desc
    }
)

/** Applies on tap and stays open, so styles can be compared. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerStylePickerSheet(selected: PlayerStyle, onSelect: (PlayerStyle) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 12.dp)) {
            Text(
                stringResource(R.string.player_style_title),
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
            )
            Text(
                stringResource(R.string.player_style_sheet_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(PlayerStyle.entries, key = { it.storageKey }) { style ->
                StyleTile(style, style == selected) { onSelect(style) }
            }
        }
    }
}

@Composable
private fun StyleTile(style: PlayerStyle, selected: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val corner by animateDpAsState(if (selected) 32.dp else 18.dp, spring(0.6f, 400f), label = "styleTile")
    Column(
        Modifier
            .clip(RoundedCornerShape(corner.coerceAtLeast(0.dp)))
            .background(if (selected) scheme.primaryContainer else scheme.surfaceContainerHigh)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(0.62f), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp))) { drawStylePreview(style, scheme) }
            if (selected) {
                Icon(
                    Icons.Rounded.Check, contentDescription = null, tint = scheme.onPrimary,
                    modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).clip(CircleShape).background(scheme.primary).padding(3.dp).size(14.dp),
                )
            }
        }
        val text = if (selected) scheme.onPrimaryContainer else scheme.onSurface
        Text(
            playerStyleName(style), color = text, maxLines = 1,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), modifier = Modifier.padding(top = 8.dp),
        )
        Text(
            playerStyleDescription(style), color = text.copy(alpha = 0.75f), minLines = 2, maxLines = 2,
            style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center,
        )
    }
}

/** A wireframe on a 62 x 100 grid. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private fun DrawScope.drawStylePreview(style: PlayerStyle, scheme: ColorScheme) {
    val u = size.width / 62f
    val field = scheme.surface
    val ink = scheme.primary
    val soft = scheme.outlineVariant
    fun box(x: Float, y: Float, w: Float, h: Float, color: Color, r: Float = 2f) =
        drawRoundRect(color, Offset(x * u, y * u), Size(w * u, h * u), CornerRadius(r * u))
    fun dot(x: Float, y: Float, r: Float, color: Color) = drawCircle(color, r * u, Offset(x * u, y * u))
    fun cut(polygon: RoundedPolygon, x: Float, y: Float, s: Float, color: Color) {
        val path: Path = polygon.toPath().asComposePath()
        path.transform(Matrix().apply { translate(x * u, y * u); scale(s * u, s * u) })
        drawPath(path, color)
    }
    drawRect(field)
    when (style) {
        PlayerStyle.CLASSIC -> {
            drawRect(scheme.primaryContainer)
            box(7f, 14f, 48f, 40f, ink, 6f)
            box(7f, 59f, 28f, 4f, scheme.onPrimaryContainer)
            box(7f, 69f, 48f, 2f, scheme.onPrimaryContainer.copy(alpha = 0.4f))
            box(7f, 77f, 13f, 14f, ink, 7f); box(22f, 77f, 18f, 14f, ink, 5f); box(42f, 77f, 13f, 14f, ink, 7f)
        }
        PlayerStyle.EDITORIAL -> {
            drawRect(scheme.primaryContainer)
            val on = scheme.onPrimaryContainer
            cut(MaterialShapes.SoftBurst, 11f, 9f, 40f, on)
            box(6f, 54f, 40f, 6f, on); box(6f, 63f, 22f, 2f, on)
            box(6f, 70f, 35f, 11f, on, 6f); dot(50f, 75.5f, 5.5f, on)
            dot(11.5f, 90f, 5.5f, on); box(21f, 89f, 35f, 2f, on)
        }
        PlayerStyle.GESTURE -> {
            box(-14f, 22f, 24f, 28f, soft, 3f); box(52f, 22f, 24f, 28f, soft, 3f)
            box(11f, 15f, 40f, 40f, ink, 5f)
            box(17f, 61f, 28f, 4f, scheme.onSurface); box(8f, 72f, 46f, 2f, soft)
            box(8f, 81f, 34f, 11f, scheme.secondaryContainer, 6f); dot(50f, 86.5f, 5.5f, scheme.primaryContainer)
        }
        PlayerStyle.CANVAS -> {
            drawRect(Brush.verticalGradient(0f to ink, 0.45f to ink, 0.72f to Color.Black, 1f to Color.Black))
            box(6f, 66f, 30f, 4f, Color.White); box(6f, 76f, 28f, 3f, Color.White); box(36f, 76f, 20f, 3f, Color.White.copy(alpha = 0.35f))
            dot(31f, 89f, 5.5f, Color.White); dot(18f, 89f, 2f, Color.White); dot(44f, 89f, 2f, Color.White)
        }
        PlayerStyle.BENTO -> {
            val tile = scheme.surfaceContainerHighest
            box(4f, 5f, 8f, 8f, tile); box(14f, 5f, 24f, 8f, tile); box(40f, 5f, 8f, 8f, tile); box(50f, 5f, 8f, 8f, tile)
            box(4f, 15f, 54f, 38f, ink, 7f); box(4f, 55f, 54f, 9f, tile, 3f)
            box(4f, 66f, 54f, 8f, tile, 3f); box(4f, 66f, 24f, 8f, scheme.primaryContainer, 3f)
            box(4f, 76f, 14f, 11f, scheme.secondaryContainer, 3f); box(20f, 76f, 22f, 11f, ink, 3f); box(44f, 76f, 14f, 11f, scheme.secondaryContainer, 3f)
            box(4f, 89f, 10f, 7f, tile); box(16f, 89f, 10f, 7f, tile); box(28f, 89f, 30f, 7f, tile)
        }
        PlayerStyle.STICKER -> {
            box(0f, 0f, 62f, 40f, scheme.primaryContainer, 0f)
            rotate(-7f, Offset(31f * u, 36f * u)) {
                cut(MaterialShapes.Clover4Leaf, 9f, 14f, 44f, scheme.secondaryContainer); cut(MaterialShapes.Clover4Leaf, 12f, 17f, 38f, ink)
            }
            box(16f, 66f, 30f, 4f, scheme.onSurface); box(8f, 77f, 46f, 2f, soft)
            dot(18f, 89f, 5f, scheme.secondaryContainer); dot(30f, 89f, 5f, scheme.secondaryContainer); dot(40f, 89f, 2f, soft); dot(48f, 89f, 2f, soft)
        }
        PlayerStyle.MORPH -> {
            val stroke = Stroke(2f * u, cap = StrokeCap.Round)
            drawArc(soft, 80f, 180f, false, Offset(8f * u, 13f * u), Size(46f * u, 46f * u), style = stroke)
            drawArc(ink, -90f, 150f, false, Offset(8f * u, 13f * u), Size(46f * u, 46f * u), style = stroke)
            cut(MaterialShapes.Cookie12Sided, 13f, 18f, 36f, ink)
            box(16f, 66f, 30f, 4f, scheme.onSurface); box(8f, 76f, 46f, 2f, soft)
            box(9f, 83f, 32f, 10f, scheme.secondaryContainer, 5f); dot(49f, 88f, 5f, scheme.primaryContainer)
        }
        PlayerStyle.DIAL -> {
            val c = Offset(31f * u, 38f * u)
            for (i in 0 until 36) rotate(i * 10f, c) {
                drawLine(if (i >= 18) ink else soft, Offset(c.x, c.y - 21f * u), Offset(c.x, c.y - 26f * u), 1.6f * u, StrokeCap.Round)
            }
            drawLine(scheme.onSurface, Offset(c.x, c.y - 19f * u), Offset(c.x, c.y - 28f * u), 2.4f * u, StrokeCap.Round)
            cut(MaterialShapes.Sunny, 19f, 26f, 24f, ink)
            box(20f, 70f, 22f, 2.5f, soft); box(16f, 76f, 30f, 4f, scheme.onSurface)
            dot(12f, 90f, 5f, scheme.secondaryContainer); dot(50f, 90f, 5f, scheme.secondaryContainer); dot(25f, 90f, 2f, ink); dot(37f, 90f, 2f, ink)
        }
        PlayerStyle.HERO -> {
            drawRect(Brush.verticalGradient(0f to ink, 0.38f to ink, 0.62f to scheme.primaryContainer, 1f to scheme.primaryContainer))
            val on = scheme.onPrimaryContainer
            box(6f, 52f, 34f, 6f, on); box(6f, 63f, 50f, 2f, on.copy(alpha = 0.4f))
            box(6f, 69f, 25f, 25f, ink, 8f)
            box(34f, 69f, 10f, 14f, on.copy(alpha = 0.2f), 5f); box(46f, 69f, 10f, 14f, on.copy(alpha = 0.2f), 5f); box(34f, 86f, 22f, 8f, on.copy(alpha = 0.2f), 4f)
        }
    }
}
