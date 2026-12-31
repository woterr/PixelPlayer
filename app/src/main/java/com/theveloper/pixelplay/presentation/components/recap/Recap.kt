package com.theveloper.pixelplay.presentation.components.recap

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.repository.MusicRepository
import com.theveloper.pixelplay.data.stats.PlaybackStatsRepository
import com.theveloper.pixelplay.data.stats.PlaybackStatsRepository.PlaybackStatsSummary
import com.theveloper.pixelplay.data.stats.StatsTimeRange
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.File
import java.text.NumberFormat
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.TextStyle
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The month to look back on: at the start of a month that is still the one before. */
internal fun recapMonth(now: ZonedDateTime): YearMonth =
    YearMonth.from(now).let { if (now.dayOfMonth <= 7) it.minusMonths(1) else it }

@HiltViewModel
class RecapViewModel @Inject constructor(
    private val stats: PlaybackStatsRepository,
    private val music: MusicRepository,
) : ViewModel() {
    data class Recap(val month: YearMonth, val summary: PlaybackStatsSummary?, val loading: Boolean)

    private val _recap = MutableStateFlow(Recap(recapMonth(ZonedDateTime.now()), null, loading = true))
    val recap: StateFlow<Recap> = _recap.asStateFlow()
    private var loading: Job? = null

    init {
        load(_recap.value.month)
    }

    fun load(month: YearMonth) {
        loading?.cancel()
        _recap.value = Recap(month, null, loading = true)
        loading = viewModelScope.launch {
            // The statistics count from the first of the month up to the given moment.
            val end = month.plusMonths(1).atDay(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() - 1
            val summary = withContext(Dispatchers.IO) {
                stats.loadSummary(
                    StatsTimeRange.MONTH, music.getListenableSongsOnce(), minOf(end, System.currentTimeMillis()),
                )
            }
            _recap.value = Recap(month, summary.takeIf { it.totalPlayCount > 0 }, loading = false)
        }
    }
}

@Composable
fun RecapButton() {
    var open by remember { mutableStateOf(false) }
    FilledIconButton(
        onClick = { open = true },
        colors = IconButtonDefaults.filledIconButtonColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) {
        Icon(Icons.Rounded.AutoAwesome, contentDescription = stringResource(R.string.recap_action))
    }
    if (open) RecapSheet(onDismiss = { open = false })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RecapSheet(onDismiss: () -> Unit, viewModel: RecapViewModel = hiltViewModel()) {
    val recap by viewModel.recap.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val colors = with(MaterialTheme.colorScheme) {
        RecapColors(primaryContainer.toArgb(), tertiaryContainer.toArgb(), onPrimaryContainer.toArgb())
    }
    var card by remember { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(recap, colors) {
        card = recap.summary?.let { summary ->
            withContext(Dispatchers.Default) { drawRecap(context, recap.month, summary, colors) }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { viewModel.load(recap.month.minusMonths(1)) }) {
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, stringResource(R.string.recap_earlier))
                }
                Text(
                    text = monthName(recap.month),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                IconButton(
                    onClick = { viewModel.load(recap.month.plusMonths(1)) },
                    enabled = recap.month < YearMonth.now(),
                ) {
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, stringResource(R.string.recap_later))
                }
            }
            val image = card
            Box(Modifier.fillMaxWidth(0.8f).aspectRatio(WIDTH / HEIGHT.toFloat()), contentAlignment = Alignment.Center) {
                when {
                    image != null -> Image(
                        bitmap = image.asImageBitmap(),
                        contentDescription = null,
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)),
                    )
                    recap.loading || recap.summary != null -> CircularProgressIndicator()
                    else -> Text(stringResource(R.string.recap_empty))
                }
            }
            Button(onClick = { image?.let(context::shareImage) }, enabled = image != null) {
                Icon(Icons.Rounded.Share, contentDescription = null)
                Text(stringResource(R.string.recap_share), Modifier.padding(start = 8.dp))
            }
        }
    }
}

private fun monthName(month: YearMonth): String =
    "${month.month.getDisplayName(TextStyle.FULL_STANDALONE, Locale.getDefault())} ${month.year}"

internal data class RecapColors(val top: Int, val bottom: Int, val text: Int)

private const val WIDTH = 1080
private const val HEIGHT = 1920

/** Drawn at story size, so it fits what messengers and social apps expect. */
private fun drawRecap(context: Context, month: YearMonth, summary: PlaybackStatsSummary, colors: RecapColors): Bitmap {
    val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.drawPaint(Paint().apply {
        shader = LinearGradient(0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat(), colors.top, colors.bottom, Shader.TileMode.CLAMP)
    })
    val margin = 90f
    var y = 230f
    fun line(text: String, size: Float, bold: Boolean = false, alpha: Int = 255, gap: Float = 1.35f) {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colors.text
            this.alpha = alpha
            textSize = size
            typeface = Typeface.create(Typeface.SANS_SERIF, if (bold) Typeface.BOLD else Typeface.NORMAL)
        }
        val fitted = TextUtils.ellipsize(text, paint, WIDTH - 2 * margin, TextUtils.TruncateAt.END).toString()
        canvas.drawText(fitted, margin, y, paint)
        y += size * gap
    }
    line(context.getString(R.string.recap_heading, monthName(month)), 92f, bold = true)
    val minutes = NumberFormat.getIntegerInstance().format(summary.totalDurationMs / 60_000)
    line(context.getString(R.string.recap_minutes, minutes), 50f, alpha = 210, gap = 3f)
    line(context.getString(R.string.recap_songs), 46f, bold = true, alpha = 180, gap = 1.8f)
    summary.topSongs.take(5).forEachIndexed { index, song ->
        line("${index + 1}  ${song.title}", 56f, bold = true, gap = 1.15f)
        line("     ${song.artist}", 40f, alpha = 190, gap = 1.75f)
    }
    y += 50f
    line(context.getString(R.string.recap_artists), 46f, bold = true, alpha = 180, gap = 1.8f)
    summary.topArtists.take(3).forEachIndexed { index, artist ->
        line("${index + 1}  ${artist.artist}", 56f, bold = true, gap = 1.45f)
    }
    y = HEIGHT - 80f
    line(context.getString(R.string.app_name), 40f, bold = true, alpha = 170)
    return bitmap
}

private fun Context.shareImage(image: Bitmap) {
    val file = File(cacheDir, "recap.png")
    file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    val uri = FileProvider.getUriForFile(this, "$packageName.provider", file)
    val send = Intent(Intent.ACTION_SEND)
        .setType("image/png")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        .apply { clipData = android.content.ClipData.newRawUri(null, uri) }
    startActivity(Intent.createChooser(send, null))
}
