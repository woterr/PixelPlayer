package com.theveloper.pixelplay.presentation.components.subcomps

import android.text.format.Formatter
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import com.theveloper.pixelplay.ui.theme.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.lyrics.ml.LyricsSyncState
import com.theveloper.pixelplay.data.lyrics.ml.LyricsSyncStep
import com.theveloper.pixelplay.data.model.Lyrics
import kotlin.math.roundToInt

@Composable
private fun LyricsSyncState.Working.label(): String {
    val text = stringResource(
        when (step) {
            LyricsSyncStep.DOWNLOADING -> R.string.lyrics_sync_step_downloading
            LyricsSyncStep.LOADING_AUDIO -> R.string.lyrics_sync_step_loading
            LyricsSyncStep.WRITING -> R.string.lyrics_sync_step_writing
            LyricsSyncStep.TIMING -> R.string.lyrics_sync_step_timing
        }
    )
    val percent = progress?.let { (it * 100).roundToInt() } ?: return text
    return stringResource(R.string.lyrics_sync_step_percent, text, percent)
}

/** The entry in the lyrics menu that times existing lyrics letter by letter. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LyricsSyncListItem(
    songId: String?,
    lyrics: Lyrics?,
    state: LyricsSyncState,
    containerColor: Color,
    onStart: () -> Unit,
    onCancel: () -> Unit,
) {
    val working = state as? LyricsSyncState.Working
    val hasText = !lyrics?.synced.isNullOrEmpty() || !lyrics?.plain.isNullOrEmpty()
    val byLetter = lyrics?.synced.orEmpty().any { line -> line.words.orEmpty().any { it.letters != null } }
    val description = when {
        working != null && working.songId != songId -> stringResource(R.string.lyrics_sync_busy)
        working != null -> working.label()
        state is LyricsSyncState.Failed && state.songId == songId -> stringResource(state.messageRes)
        byLetter -> stringResource(R.string.lyrics_sync_already)
        else -> stringResource(R.string.lyrics_sync_description)
    }
    ListItem(
        headlineContent = { Text(stringResource(R.string.lyrics_sync_title)) },
        supportingContent = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(description)
                if (working != null) {
                    val progress = working.progress
                    if (progress == null) {
                        LinearWavyProgressIndicator(Modifier.fillMaxWidth())
                    } else {
                        LinearWavyProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        },
        leadingContent = { Icon(Icons.Rounded.GraphicEq, contentDescription = null) },
        trailingContent = if (working == null) null else {
            {
                IconButton(onClick = onCancel) {
                    Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.common_cancel))
                }
            }
        },
        colors = ListItemDefaults.colors(containerColor = containerColor),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .clickable(enabled = songId != null && hasText && working == null, onClick = onStart),
    )
}

/** Offers to write the lyrics from the audio, for songs that have none. */
@Composable
fun GenerateLyricsButton(state: LyricsSyncState, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        FilledTonalButton(
            onClick = onClick,
            enabled = state !is LyricsSyncState.Working,
            modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.filledTonalButtonColors(
                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
            ),
        ) {
            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(20.dp))
            Text(stringResource(R.string.lyrics_generate_action), modifier = Modifier.padding(start = 8.dp))
        }
        Text(
            text = stringResource(
                if (state is LyricsSyncState.Working) R.string.lyrics_sync_busy else R.string.lyrics_generate_description
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}

/** Fills the "no lyrics" dialog while they are being written. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun GenerateLyricsProgress(state: LyricsSyncState.Working, onCancel: () -> Unit, onHide: () -> Unit) {
    Column(
        modifier = Modifier.padding(top = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        val progress = state.progress
        if (progress == null) {
            CircularWavyProgressIndicator(Modifier.size(72.dp))
        } else {
            CircularWavyProgressIndicator(progress = { progress }, modifier = Modifier.size(72.dp))
        }
        Text(state.label(), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Text(
            stringResource(R.string.lyrics_generate_background_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        FilledTonalButton(onClick = onHide, modifier = Modifier.fillMaxWidth().height(52.dp)) {
            Text(stringResource(R.string.lyrics_generate_hide))
        }
        TextButton(onClick = onCancel, modifier = Modifier.fillMaxWidth().height(52.dp)) {
            Text(stringResource(R.string.common_cancel))
        }
    }
}

/** Asks before fetching a few hundred megabytes. */
@Composable
fun LyricsModelDownloadDialog(state: LyricsSyncState, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    if (state !is LyricsSyncState.NeedsDownload) return
    val size = Formatter.formatShortFileSize(LocalContext.current, state.bytes)
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.Download, contentDescription = null) },
        title = { Text(stringResource(R.string.lyrics_model_download_title, size)) },
        text = { Text(stringResource(R.string.lyrics_model_download_text)) },
        confirmButton = { Button(onClick = onConfirm) { Text(stringResource(R.string.lyrics_model_download_confirm)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )
}
