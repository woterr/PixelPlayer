package com.theveloper.pixelplay.presentation.screens

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Animation
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Title
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.glance.GlanceService
import com.theveloper.pixelplay.presentation.viewmodel.AutomationViewModel
import kotlin.math.roundToInt

/** The cover on the always-on display. Android's accessibility switch is what turns it on. */
@Composable
internal fun GlanceSettings(viewModel: AutomationViewModel) {
    val isOn by GlanceService.isOn.collectAsStateWithLifecycle()
    val saved by viewModel.glance.collectAsStateWithLifecycle()
    val isNew by viewModel.isGlanceNew.collectAsStateWithLifecycle()
    var options by remember(saved) { mutableStateOf(saved) }
    var isAsking by remember { mutableStateOf(false) }
    val context = LocalContext.current

    SettingsSubsection(title = stringResource(R.string.glance_title)) {
        SwitchSettingItem(
            title = stringResource(R.string.glance_title),
            subtitle = stringResource(R.string.glance_text),
            checked = isOn,
            onCheckedChange = {
                viewModel.markGlanceSeen()
                if (it) isAsking = true else GlanceService.turnOff()
            },
            leadingIcon = { GlanceIcon(Icons.Rounded.Bedtime) },
            isNew = isNew,
        )
        if (isOn) {
            SwitchSettingItem(
                title = stringResource(R.string.glance_moving),
                subtitle = stringResource(R.string.glance_moving_text),
                checked = options.moving,
                onCheckedChange = { viewModel.saveGlance(options.copy(moving = it)) },
                leadingIcon = { GlanceIcon(Icons.Rounded.Animation) },
            )
            SwitchSettingItem(
                title = stringResource(R.string.glance_song),
                subtitle = stringResource(R.string.glance_song_text),
                checked = options.showTitle,
                onCheckedChange = { viewModel.saveGlance(options.copy(showTitle = it)) },
                leadingIcon = { GlanceIcon(Icons.Rounded.Title) },
            )
            SliderSettingsItem(
                label = stringResource(R.string.glance_height),
                value = options.heightPercent.toFloat(),
                valueRange = 20f..85f,
                steps = 0,
                onValueChange = { options = options.copy(heightPercent = it.roundToInt()) },
                onValueChangeFinished = { viewModel.saveGlance(options) },
                valueText = { "${it.roundToInt()}%" },
            )
            SliderSettingsItem(
                label = stringResource(R.string.glance_size),
                value = options.sizePercent.toFloat(),
                valueRange = 24f..70f,
                steps = 0,
                onValueChange = { options = options.copy(sizePercent = it.roundToInt()) },
                onValueChangeFinished = { viewModel.saveGlance(options) },
                valueText = { "${it.roundToInt()}%" },
            )
            val hasDisplay = remember {
                Settings.Secure.getInt(context.contentResolver, "doze_always_on", 1) == 1
            }
            if (!hasDisplay) {
                Text(
                    stringResource(R.string.glance_no_aod),
                    modifier = Modifier.padding(16.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    if (isAsking) {
        AlertDialog(
            onDismissRequest = { isAsking = false },
            title = { Text(stringResource(R.string.glance_allow_title)) },
            text = { Text(stringResource(R.string.glance_allow_text)) },
            confirmButton = {
                TextButton(onClick = {
                    isAsking = false
                    runCatching { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                }) { Text(stringResource(R.string.glance_allow)) }
            },
            dismissButton = {
                TextButton(onClick = { isAsking = false }) { Text(stringResource(R.string.common_cancel)) }
            },
        )
    }
}

@Composable
private fun GlanceIcon(icon: ImageVector) =
    Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
