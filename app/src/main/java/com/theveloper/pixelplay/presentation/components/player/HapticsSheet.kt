package com.theveloper.pixelplay.presentation.components.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.playback.PlaybackExtras
import kotlin.math.roundToInt

/** How strongly the phone moves with the music. Each step is felt while the slider moves. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HapticsSheet(
    on: Boolean,
    strength: Float,
    onChange: (on: Boolean, strength: Float) -> Unit,
    onDismiss: () -> Unit,
) {
    var shown by remember { mutableFloatStateOf(strength) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 24.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.extras_haptics_title),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                Switch(checked = on, onCheckedChange = { onChange(it, shown) })
            }
            val label = stringResource(R.string.extras_haptic_strength)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                Text(
                    hapticPercent(shown),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Slider(
                value = shown,
                onValueChange = { value ->
                    val step = (value / STEP).roundToInt() * STEP
                    if (step != shown) {
                        shown = step
                        // Whoever moves the slider wants to feel something.
                        onChange(true, step)
                    }
                },
                valueRange = PlaybackExtras.HAPTIC_RANGE,
                modifier = Modifier.semantics { contentDescription = label },
            )
            Text(
                stringResource(R.string.extras_haptic_strength_text),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 16.dp),
            )
        }
    }
}

internal fun hapticPercent(strength: Float) = "${(strength * 100).roundToInt()}%"

private const val STEP = 0.05f
