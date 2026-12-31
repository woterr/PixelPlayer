package com.theveloper.pixelplay.presentation.screens

import android.Manifest
import android.os.Build
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Dock
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.automation.DeviceProfile
import com.theveloper.pixelplay.data.automation.MusicAlarm
import com.theveloper.pixelplay.data.automation.MusicSource
import com.theveloper.pixelplay.data.equalizer.EqualizerPreset
import com.theveloper.pixelplay.data.model.Playlist
import com.theveloper.pixelplay.dock.DockPicker
import com.theveloper.pixelplay.presentation.components.MiniPlayerHeight
import com.theveloper.pixelplay.presentation.viewmodel.AutomationViewModel
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/** Music that starts by itself: Bluetooth devices, alarms and downloads. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AutomationScreen(onBack: () -> Unit, viewModel: AutomationViewModel = hiltViewModel()) {
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    val devices by viewModel.devices.collectAsStateWithLifecycle()
    val alarms by viewModel.alarms.collectAsStateWithLifecycle()
    val downloads by viewModel.autoDownload.collectAsStateWithLifecycle()
    val presets by viewModel.eqPresets.collectAsStateWithLifecycle()
    val bluetoothReady by viewModel.bluetoothReady.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var editedDevice by remember { mutableStateOf<DeviceProfile?>(null) }
    var editedAlarm by remember { mutableStateOf<MusicAlarm?>(null) }

    val bluetoothPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        viewModel.loadPairedDevices()
    }
    LaunchedEffect(Unit) { viewModel.loadPairedDevices() }

    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = { Text(stringResource(R.string.automation_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.common_back))
                    }
                },
                scrollBehavior = scroll,
            )
        },
    ) { padding ->
        LazyColumn(
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = padding.calculateTopPadding(),
                bottom = MiniPlayerHeight + 24.dp +
                    WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
            ),
        ) {
            item {
                SettingsSubsection(title = stringResource(R.string.automation_devices)) {
                    if (!bluetoothReady && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        SettingsItem(
                            title = stringResource(R.string.automation_devices_allow),
                            subtitle = stringResource(R.string.automation_devices_text),
                            leadingIcon = { RowIcon(Icons.Rounded.Bluetooth) },
                            onClick = { bluetoothPermission.launch(Manifest.permission.BLUETOOTH_CONNECT) },
                        )
                    } else if (devices.isEmpty()) {
                        SettingsItem(
                            title = stringResource(R.string.automation_devices_none),
                            subtitle = stringResource(R.string.automation_devices_text),
                            leadingIcon = { RowIcon(Icons.Rounded.Bluetooth) },
                            onClick = viewModel::loadPairedDevices,
                        )
                    }
                    devices.forEach { device ->
                        SettingsItem(
                            title = device.name,
                            subtitle = deviceSummary(device, playlists, presets),
                            leadingIcon = { RowIcon(Icons.Rounded.Bluetooth) },
                            onClick = { editedDevice = device },
                        )
                    }
                }
            }
            item {
                SettingsSubsection(title = stringResource(R.string.automation_alarms)) {
                    alarms.forEach { alarm ->
                        SettingsItem(
                            title = alarmTime(alarm),
                            subtitle = "${alarmDays(alarm)} · ${sourceName(alarm.source, playlists)}",
                            leadingIcon = { RowIcon(Icons.Rounded.Alarm) },
                            trailingIcon = {
                                Switch(
                                    checked = alarm.enabled,
                                    onCheckedChange = { viewModel.saveAlarm(alarm.copy(enabled = it)) },
                                )
                            },
                            onClick = { editedAlarm = alarm },
                        )
                    }
                    SettingsItem(
                        title = stringResource(R.string.automation_alarm_add),
                        subtitle = stringResource(R.string.automation_alarm_text),
                        leadingIcon = { RowIcon(Icons.Rounded.Add) },
                        onClick = { editedAlarm = viewModel.newAlarm() },
                    )
                }
            }
            item {
                SettingsSubsection(title = stringResource(R.string.dock_setting_title)) {
                    SettingsItem(
                        title = stringResource(R.string.dock_setting_title),
                        subtitle = stringResource(R.string.dock_setting_text),
                        leadingIcon = { RowIcon(Icons.Rounded.Dock) },
                        onClick = {
                            runCatching {
                                context.startActivity(android.content.Intent(android.provider.Settings.ACTION_DREAM_SETTINGS))
                            }
                        },
                    )
                    val dockDesign by viewModel.dockDesign.collectAsStateWithLifecycle()
                    dockDesign?.let { DockPicker(it, viewModel::saveDockDesign, Modifier.padding(top = 12.dp)) }
                    Text(
                        stringResource(R.string.dock_designs_hint),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            item { GlanceSettings(viewModel) }
            item {
                SettingsSubsection(title = stringResource(R.string.automation_downloads)) {
                    SwitchSettingItem(
                        title = stringResource(R.string.automation_download_liked),
                        subtitle = stringResource(R.string.automation_download_text),
                        checked = downloads.liked,
                        onCheckedChange = { viewModel.setAutoDownload(downloads.copy(liked = it)) },
                        leadingIcon = { RowIcon(Icons.Rounded.Favorite) },
                    )
                    playlists.forEach { playlist ->
                        SwitchSettingItem(
                            title = playlist.name,
                            subtitle = stringResource(R.string.automation_download_playlist),
                            checked = playlist.id in downloads.playlistIds,
                            onCheckedChange = { on ->
                                val ids = downloads.playlistIds
                                viewModel.setAutoDownload(
                                    downloads.copy(playlistIds = if (on) ids + playlist.id else ids - playlist.id)
                                )
                            },
                            leadingIcon = { RowIcon(Icons.Rounded.QueueMusic) },
                        )
                    }
                }
            }
        }
    }

    editedDevice?.let { device ->
        DeviceSheet(
            device = device,
            playlists = playlists,
            presets = presets,
            onSave = viewModel::saveDevice,
            onDismiss = { editedDevice = null },
        )
    }
    editedAlarm?.let { alarm ->
        AlarmSheet(
            alarm = alarm,
            isNew = alarms.none { it.id == alarm.id },
            playlists = playlists,
            onSave = viewModel::saveAlarm,
            onDelete = { viewModel.removeAlarm(alarm) },
            onDismiss = { editedAlarm = null },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun DeviceSheet(
    device: DeviceProfile,
    playlists: List<Playlist>,
    presets: List<EqualizerPreset>,
    onSave: (DeviceProfile) -> Unit,
    onDismiss: () -> Unit,
) {
    var profile by remember(device.address) { mutableStateOf(device) }
    EditSheet(device.name, onDismiss) {
        Label(R.string.automation_when_connected)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Choice(stringResource(R.string.automation_do_nothing), profile.autoplay == null) {
                profile = profile.copy(autoplay = null)
            }
            SourceChoices(profile.autoplay, playlists) { profile = profile.copy(autoplay = it) }
        }
        profile.autoplay?.let { source ->
            ShuffleRow(source) { profile = profile.copy(autoplay = it) }
        }
        Label(R.string.automation_sound)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Choice(stringResource(R.string.automation_usual_sound), profile.eqPreset == null) {
                profile = profile.copy(eqPreset = null)
            }
            presets.forEach { preset ->
                Choice(preset.displayName, profile.eqPreset == preset.name) {
                    profile = profile.copy(eqPreset = preset.name)
                }
            }
        }
        SaveRow(onDelete = null) {
            onSave(profile)
            onDismiss()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun AlarmSheet(
    alarm: MusicAlarm,
    isNew: Boolean,
    playlists: List<Playlist>,
    onSave: (MusicAlarm) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val time = rememberTimePickerState(alarm.hour, alarm.minute, DateFormat.is24HourFormat(context))
    var edited by remember(alarm.id) { mutableStateOf(alarm) }
    var volume by remember(alarm.id) { mutableFloatStateOf(alarm.volumePercent.toFloat()) }
    EditSheet(stringResource(R.string.alarm_title), onDismiss) {
        TimePicker(time, modifier = Modifier.align(Alignment.CenterHorizontally))
        Label(R.string.automation_alarm_days)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DayOfWeek.entries.forEach { day ->
                Choice(day.getDisplayName(TextStyle.SHORT, Locale.getDefault()), day.value in edited.days) {
                    val days = edited.days
                    edited = edited.copy(days = if (day.value in days) days - day.value else days + day.value)
                }
            }
        }
        Label(R.string.automation_alarm_music)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SourceChoices(edited.source, playlists) { edited = edited.copy(source = it) }
        }
        ShuffleRow(edited.source) { edited = edited.copy(source = it) }
        Label(R.string.automation_alarm_volume)
        Slider(value = volume, onValueChange = { volume = it }, valueRange = 10f..100f)
        SaveRow(onDelete = if (isNew) null else ({ onDelete(); onDismiss() })) {
            onSave(edited.copy(hour = time.hour, minute = time.minute, volumePercent = volume.toInt(), enabled = true))
            onDismiss()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditSheet(
    title: String,
    onDismiss: () -> Unit,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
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
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            content()
        }
    }
}

@Composable
private fun SourceChoices(selected: MusicSource?, playlists: List<Playlist>, onSelect: (MusicSource) -> Unit) {
    val shuffle = selected?.shuffle ?: true
    Choice(stringResource(R.string.automation_resume), selected?.kind == MusicSource.Kind.RESUME) {
        onSelect(MusicSource(MusicSource.Kind.RESUME, shuffle = shuffle))
    }
    Choice(stringResource(R.string.automation_liked), selected?.kind == MusicSource.Kind.FAVORITES) {
        onSelect(MusicSource(MusicSource.Kind.FAVORITES, shuffle = shuffle))
    }
    playlists.forEach { playlist ->
        Choice(playlist.name, selected?.kind == MusicSource.Kind.PLAYLIST && selected.playlistId == playlist.id) {
            onSelect(MusicSource(MusicSource.Kind.PLAYLIST, playlist.id, shuffle))
        }
    }
}

@Composable
private fun ShuffleRow(source: MusicSource, onChange: (MusicSource) -> Unit) {
    if (source.kind == MusicSource.Kind.RESUME) return
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.common_shuffle), Modifier.weight(1f))
        Switch(checked = source.shuffle, onCheckedChange = { onChange(source.copy(shuffle = it)) })
    }
}

@Composable
private fun SaveRow(onDelete: (() -> Unit)?, onSave: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
        if (onDelete != null) TextButton(onClick = onDelete) { Text(stringResource(R.string.common_delete)) }
        Button(onClick = onSave, modifier = Modifier.padding(start = 8.dp)) {
            Text(stringResource(R.string.automation_save))
        }
    }
}

@Composable
private fun Label(text: Int) =
    Text(stringResource(text), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))

@Composable
private fun Choice(label: String, selected: Boolean, onClick: () -> Unit) =
    FilterChip(selected = selected, onClick = onClick, label = { Text(label) })

@Composable
private fun RowIcon(icon: ImageVector) =
    Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)

@Composable
private fun sourceName(source: MusicSource, playlists: List<Playlist>): String = when (source.kind) {
    MusicSource.Kind.RESUME -> stringResource(R.string.automation_resume)
    MusicSource.Kind.FAVORITES -> stringResource(R.string.automation_liked)
    MusicSource.Kind.PLAYLIST -> playlists.find { it.id == source.playlistId }?.name
        ?: stringResource(R.string.automation_playlist_gone)
}

@Composable
private fun deviceSummary(device: DeviceProfile, playlists: List<Playlist>, presets: List<EqualizerPreset>): String =
    listOfNotNull(
        device.autoplay?.let { stringResource(R.string.automation_plays, sourceName(it, playlists)) },
        device.eqPreset?.let { name -> presets.find { it.name == name }?.displayName ?: name },
    ).joinToString(" · ").ifEmpty { stringResource(R.string.automation_do_nothing) }

@Composable
private fun alarmTime(alarm: MusicAlarm): String {
    val pattern = if (DateFormat.is24HourFormat(LocalContext.current)) "HH:mm" else "h:mm a"
    return LocalTime.of(alarm.hour, alarm.minute).format(DateTimeFormatter.ofPattern(pattern))
}

@Composable
private fun alarmDays(alarm: MusicAlarm): String = when (alarm.days.size) {
    0 -> stringResource(R.string.automation_once)
    7 -> stringResource(R.string.automation_every_day)
    else -> alarm.days.sorted().joinToString(" ") { DayOfWeek.of(it).getDisplayName(TextStyle.SHORT, Locale.getDefault()) }
}
