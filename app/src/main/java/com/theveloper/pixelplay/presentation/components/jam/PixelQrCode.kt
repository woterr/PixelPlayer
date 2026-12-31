package com.theveloper.pixelplay.presentation.components.jam

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import com.theveloper.pixelplay.ui.theme.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A QR matrix encoded once and drawn as crisp 1-module blocks. */
class QrMatrix private constructor(
    val size: Int,
    private val bits: BooleanArray,
) {
    operator fun get(x: Int, y: Int): Boolean = bits[y * size + x]

    companion object {
        fun encode(content: String): QrMatrix? = runCatching {
            val hints = mapOf(
                EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.H,
                EncodeHintType.MARGIN to 2,
                EncodeHintType.CHARACTER_SET to "UTF-8",
            )
            val matrix = QRCodeWriter().encode(
                content,
                BarcodeFormat.QR_CODE,
                // The smallest there is: one pixel for each block.
                0,
                0,
                hints,
            )
            val size = matrix.width
            val bits = BooleanArray(size * size)
            for (y in 0 until size) {
                for (x in 0 until size) {
                    bits[y * size + x] = matrix.get(x, y)
                }
            }
            QrMatrix(size, bits)
        }.getOrNull()
    }
}

@Composable
fun PixelQrCode(
    content: String,
    modifier: Modifier = Modifier,
    foreground: Color = MaterialTheme.colorScheme.onSurface,
    background: Color = MaterialTheme.colorScheme.surface,
) {
    // Encoding takes a moment, and the sheet it is in should not wait for it.
    val matrix by produceState<QrMatrix?>(null, content) {
        value = withContext(Dispatchers.Default) { QrMatrix.encode(content) }
    }
    Spacer(
        modifier = modifier
            .aspectRatio(1f)
            .semantics { contentDescription = "Pixel Jam QR code" }
            .drawWithCache {
                val code = matrix
                val path = code?.toPath(size.minDimension / code.size)
                onDrawBehind {
                    drawRect(background)
                    path?.let { drawPath(it, foreground) }
                }
            },
    )
}

/** All blocks as one shape, those next to each other in a row joined. */
private fun QrMatrix.toPath(module: Float): Path = Path().apply {
    for (y in 0 until size) {
        var x = 0
        while (x < size) {
            val start = x
            while (x < size && get(x, y)) x++
            // A bit of overlap, or hairlines show between the rows.
            if (x > start) addRect(Rect(start * module, y * module, x * module, (y + 1) * module + 0.35f))
            x++
        }
    }
}

@Composable
fun PixelQrCard(
    code: String,
    link: String,
    modifier: Modifier = Modifier,
    foreground: Color = MaterialTheme.colorScheme.onSurface,
    background: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        color = background,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PixelQrCode(
                content = link,
                modifier = Modifier.size(208.dp),
                foreground = foreground,
                background = MaterialTheme.colorScheme.surface,
            )
            Text(
                text = code,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 30.sp,
                letterSpacing = 9.sp,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}
