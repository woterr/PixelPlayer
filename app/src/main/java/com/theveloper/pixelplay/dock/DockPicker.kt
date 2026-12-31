package com.theveloper.pixelplay.dock

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.model.SyncedLine
import kotlinx.coroutines.flow.MutableStateFlow

/** The designs themselves, small and running, with a made-up song. */
@Composable
internal fun DockPicker(selected: DockDesign, onSelect: (DockDesign) -> Unit, modifier: Modifier = Modifier) {
    val state = rememberSampleState()
    LazyRow(
        modifier,
        contentPadding = PaddingValues(horizontal = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(DockDesign.entries, key = { it.id }) { design ->
            val outline by animateColorAsState(
                if (design == selected) MaterialTheme.colorScheme.primary else Color.Transparent, label = "outline",
            )
            Column(
                Modifier
                    .width(CARD_WIDTH.dp)
                    .selectable(design == selected, role = Role.RadioButton) { onSelect(design) }
            ) {
                Box(
                    Modifier
                        .border(2.5.dp, outline, RoundedCornerShape(16.dp))
                        .padding(5.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .size((CARD_WIDTH - 10).dp, ((CARD_WIDTH - 10) * 0.5f).dp)
                        .clearAndSetSemantics { }
                ) {
                    val density = LocalDensity.current
                    // Laid out as if on a whole phone, then drawn small.
                    CompositionLocalProvider(LocalDensity provides Density(density.density * PREVIEW_SCALE, 1f)) {
                        Box(Modifier.fillMaxSize()) { DockDesignContent(design, state) }
                    }
                }
                Text(
                    stringResource(design.title),
                    Modifier.padding(start = 8.dp, top = 6.dp),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    stringResource(design.text),
                    Modifier.padding(start = 8.dp, end = 8.dp, top = 2.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun rememberSampleState(): DockState {
    val title = stringResource(R.string.dock_sample_title)
    val artist = stringResource(R.string.dock_sample_artist)
    val first = stringResource(R.string.dock_sample_line_1)
    val second = stringResource(R.string.dock_sample_line_2)
    val third = stringResource(R.string.dock_sample_line_3)
    return remember(title, first) {
        val bitmap = sampleCover()
        val colors = dockColors(bitmap)
        DockState(
            songId = "sample",
            title = title,
            artist = artist,
            lines = listOf(SyncedLine(0, first), SyncedLine(4_000, second), SyncedLine(8_000, third)),
            playing = true,
            minute = 0,
            cover = DockCover(bitmap.asImageBitmap(), colors),
            colors = colors,
            position = { 5_000L },
            progress = { 0.35f },
            positions = MutableStateFlow(5_000L),
        )
    }
}

/** A sunset over water, so the previews need no real cover. */
private fun sampleCover(): Bitmap {
    val size = 360
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val high = size.toFloat()
    paint.shader = LinearGradient(
        0f, 0f, 0f, high * 0.62f,
        intArrayOf(0xFF2B2A6B.toInt(), 0xFFB5477F.toInt(), 0xFFFF9A5C.toInt()), null, Shader.TileMode.CLAMP,
    )
    canvas.drawRect(0f, 0f, high, high * 0.62f, paint)
    paint.shader = LinearGradient(
        0f, high * 0.62f, 0f, high, 0xFF7A3B78.toInt(), 0xFF14204A.toInt(), Shader.TileMode.CLAMP,
    )
    canvas.drawRect(0f, high * 0.62f, high, high, paint)
    paint.shader = null
    paint.color = 0xFFFFE2A8.toInt()
    canvas.save()
    canvas.clipRect(0f, 0f, high, high * 0.62f)
    canvas.drawCircle(high * 0.56f, high * 0.55f, high * 0.19f, paint)
    canvas.restore()
    for (row in 0 until 6) {
        paint.alpha = 190 - row * 28
        val half = high * (0.17f - row * 0.018f)
        val top = high * (0.655f + row * 0.05f)
        canvas.drawRect(high * 0.56f - half, top, high * 0.56f + half, top + high * 0.012f, paint)
    }
    return bitmap
}

private const val CARD_WIDTH = 252
private const val PREVIEW_SCALE = 0.29f
