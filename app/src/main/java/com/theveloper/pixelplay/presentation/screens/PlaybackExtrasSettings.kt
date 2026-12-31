package com.theveloper.pixelplay.presentation.screens

import android.text.format.Formatter
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AllInclusive
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.NetworkCell
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.playback.PlaybackExtras
import com.theveloper.pixelplay.data.playback.haptics.BeatHaptics
import com.theveloper.pixelplay.presentation.components.player.hapticPercent
import com.theveloper.pixelplay.presentation.viewmodel.PlaybackExtrasViewModel

/** Autoplay, stream cache, speed, silence skipping, SponsorBlock and haptics. */
@Composable
internal fun PlaybackExtrasSettings(viewModel: PlaybackExtrasViewModel = hiltViewModel()) {
    val extras by viewModel.extras.collectAsStateWithLifecycle()
    val cacheBytes by viewModel.cacheBytes.collectAsStateWithLifecycle()
    val context = LocalContext.current

    SettingsSubsection(title = stringResource(R.string.extras_section_queue)) {
        SwitchSettingItem(
            title = stringResource(R.string.extras_autoplay_title),
            subtitle = stringResource(R.string.extras_autoplay_subtitle),
            checked = extras.autoplayRadio,
            onCheckedChange = { on -> viewModel.update { it.copy(autoplayRadio = on) } },
            leadingIcon = { SectionIcon(Icons.Rounded.AllInclusive) },
        )
        ThemeSelectorItem(
            label = stringResource(R.string.extras_cache_title),
            description = stringResource(R.string.extras_cache_subtitle),
            options = CACHE_SIZES_MB.associate { mb ->
                mb.toString() to when {
                    mb == 0 -> stringResource(R.string.extras_cache_off)
                    mb >= 1024 -> stringResource(R.string.extras_cache_gb, mb / 1024)
                    else -> stringResource(R.string.extras_cache_mb, mb)
                }
            },
            selectedKey = extras.streamCacheMb.toString(),
            onSelectionChanged = { mb -> viewModel.update { it.copy(streamCacheMb = mb.toInt()) } },
            leadingIcon = { SectionIcon(Icons.Rounded.CloudDownload) },
        )
        if (cacheBytes > 0L) {
            SettingsItem(
                title = stringResource(R.string.extras_cache_clear_title),
                subtitle = stringResource(
                    R.string.extras_cache_clear_subtitle,
                    Formatter.formatShortFileSize(context, cacheBytes),
                ),
                leadingIcon = { SectionIcon(Icons.Rounded.DeleteSweep) },
                onClick = viewModel::clearCache,
            )
        }
        if (extras.streamCacheMb > 0) {
            SwitchSettingItem(
                title = stringResource(R.string.extras_preload_title),
                subtitle = stringResource(R.string.extras_preload_subtitle),
                checked = extras.preloadFullyOnMobileData,
                onCheckedChange = { on -> viewModel.update { it.copy(preloadFullyOnMobileData = on) } },
                leadingIcon = { SectionIcon(Icons.Rounded.NetworkCell) },
            )
        }
    }

    SettingsSubsection(title = stringResource(R.string.extras_section_sound)) {
        RateSlider(R.string.extras_speed_title, extras.speed, PlaybackExtras.SPEED_RANGE) { speed ->
            viewModel.update { it.copy(speed = speed) }
        }
        RateSlider(R.string.extras_pitch_title, extras.pitch, PlaybackExtras.PITCH_RANGE) { pitch ->
            viewModel.update { it.copy(pitch = pitch) }
        }
        if (extras.speed != 1f || extras.pitch != 1f) {
            SettingsItem(
                title = stringResource(R.string.extras_reset_speed_title),
                subtitle = stringResource(R.string.extras_reset_speed_subtitle),
                leadingIcon = { SectionIcon(Icons.Rounded.RestartAlt) },
                onClick = { viewModel.update { it.copy(speed = 1f, pitch = 1f) } },
            )
        }
        SwitchSettingItem(
            title = stringResource(R.string.extras_skip_silence_title),
            subtitle = stringResource(R.string.extras_skip_silence_subtitle),
            checked = extras.skipSilence,
            onCheckedChange = { on -> viewModel.update { it.copy(skipSilence = on) } },
            leadingIcon = { SectionIcon(Icons.Rounded.FastForward) },
        )
        SwitchSettingItem(
            title = stringResource(R.string.extras_sponsorblock_title),
            subtitle = stringResource(R.string.extras_sponsorblock_subtitle),
            checked = extras.sponsorBlock,
            onCheckedChange = { on -> viewModel.update { it.copy(sponsorBlock = on) } },
            leadingIcon = { SectionIcon(Icons.Rounded.SkipNext) },
        )
        val hapticsSupported = remember { BeatHaptics.isSupported(context) }
        SwitchSettingItem(
            title = stringResource(R.string.extras_haptics_title),
            subtitle = stringResource(
                if (hapticsSupported) R.string.extras_haptics_subtitle else R.string.extras_haptics_unsupported
            ),
            checked = extras.musicHaptics && hapticsSupported,
            onCheckedChange = { on -> viewModel.update { it.copy(musicHaptics = on) } },
            leadingIcon = { SectionIcon(Icons.Rounded.Vibration) },
            enabled = hapticsSupported,
        )
        if (extras.musicHaptics && hapticsSupported) {
            RateSlider(R.string.extras_haptic_strength, extras.hapticStrength, PlaybackExtras.HAPTIC_RANGE, ::hapticPercent) { strength ->
                viewModel.update { it.copy(hapticStrength = strength) }
            }
        }
    }
}

/** Saves on release; steps of 0.05 keep "normal" easy to hit. */
@Composable
private fun RateSlider(
    label: Int,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    text: (Float) -> String = { String.format(java.util.Locale.getDefault(), "%.2f×", it) },
    onChange: (Float) -> Unit,
) {
    var dragged by remember(value) { mutableFloatStateOf(value) }
    SliderSettingsItem(
        label = stringResource(label),
        value = dragged,
        valueRange = range,
        steps = ((range.endInclusive - range.start) / RATE_STEP).toInt() - 1,
        onValueChange = { dragged = Math.round(it / RATE_STEP) * RATE_STEP },
        onValueChangeFinished = { onChange(dragged) },
        valueText = text,
    )
}

@Composable
private fun SectionIcon(icon: ImageVector) {
    Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
}

private const val RATE_STEP = 0.05f
private val CACHE_SIZES_MB = listOf(0, 256, 512, 1024, 2048, 4096)
