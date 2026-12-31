package com.theveloper.pixelplay.presentation.viewmodel

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.theveloper.pixelplay.data.automation.AutoDownload
import com.theveloper.pixelplay.data.automation.AutomationPreferences
import com.theveloper.pixelplay.data.automation.DeviceProfile
import com.theveloper.pixelplay.data.automation.MusicAlarm
import com.theveloper.pixelplay.data.automation.MusicAlarmScheduler
import com.theveloper.pixelplay.data.equalizer.EqualizerPreset
import com.theveloper.pixelplay.data.model.Playlist
import com.theveloper.pixelplay.data.preferences.DesignPreferences
import com.theveloper.pixelplay.data.preferences.EqualizerPreferencesRepository
import com.theveloper.pixelplay.data.preferences.NewSettings
import com.theveloper.pixelplay.data.preferences.PlaylistPreferencesRepository
import com.theveloper.pixelplay.dock.DockDesign
import com.theveloper.pixelplay.dock.DockPreferences
import com.theveloper.pixelplay.glance.GlanceOptions
import com.theveloper.pixelplay.glance.GlancePreferences
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class AutomationViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val preferences: AutomationPreferences,
    private val scheduler: MusicAlarmScheduler,
    private val glancePreferences: GlancePreferences,
    private val dockPreferences: DockPreferences,
    private val designPreferences: DesignPreferences,
    playlistPreferences: PlaylistPreferencesRepository,
    equalizerPreferences: EqualizerPreferencesRepository,
) : ViewModel() {
    val playlists: StateFlow<List<Playlist>> = playlistPreferences.userPlaylistsFlow.shared(emptyList())
    val alarms: StateFlow<List<MusicAlarm>> = preferences.alarms.shared(emptyList())
    val autoDownload: StateFlow<AutoDownload> = preferences.autoDownload.shared(AutoDownload())
    val eqPresets: StateFlow<List<EqualizerPreset>> =
        equalizerPreferences.customPresetsFlow.map { EqualizerPreset.ALL_PRESETS + it }.shared(EqualizerPreset.ALL_PRESETS)

    val glance: StateFlow<GlanceOptions> = glancePreferences.options.shared(GlanceOptions())

    val dockDesign: StateFlow<DockDesign?> = dockPreferences.design.map<DockDesign, DockDesign?> { it }.shared(null)

    fun saveDockDesign(design: DockDesign) {
        viewModelScope.launch { dockPreferences.save(design) }
    }

    /** Whether the music glance still has its dot. */
    val isGlanceNew: StateFlow<Boolean> = designPreferences.seen.map { NewSettings.GLANCE !in it }.shared(false)

    fun saveGlance(options: GlanceOptions) {
        viewModelScope.launch { glancePreferences.save(options) }
    }

    fun markGlanceSeen() {
        viewModelScope.launch { designPreferences.markSeen(setOf(NewSettings.GLANCE)) }
    }

    private val paired = MutableStateFlow<List<DeviceProfile>>(emptyList())

    /** Paired devices, with their settings where there are any. */
    val devices: StateFlow<List<DeviceProfile>> = combine(paired, preferences.devices) { found, saved ->
        saved + found.filter { device -> saved.none { it.address == device.address } }
    }.shared(emptyList())

    private val _bluetoothReady = MutableStateFlow(false)
    val bluetoothReady: StateFlow<Boolean> = _bluetoothReady.asStateFlow()

    /** Call again after the permission was given. */
    @SuppressLint("MissingPermission")
    fun loadPairedDevices() {
        paired.value = runCatching {
            context.getSystemService(BluetoothManager::class.java).adapter.bondedDevices
                .map { DeviceProfile(address = it.address, name = it.name ?: it.address) }
                .sortedBy { it.name.lowercase() }
        }.onSuccess { _bluetoothReady.value = true }.getOrDefault(emptyList())
    }

    fun saveDevice(profile: DeviceProfile) {
        viewModelScope.launch {
            if (profile.autoplay == null && profile.eqPreset == null) preferences.removeDevice(profile.address)
            else preferences.saveDevice(profile)
        }
    }

    fun newAlarm() = MusicAlarm(id = (alarms.value.maxOfOrNull { it.id } ?: 0) + 1, hour = 7, minute = 0)

    fun saveAlarm(alarm: MusicAlarm) {
        viewModelScope.launch {
            preferences.saveAlarm(alarm)
            scheduler.schedule(alarm)
        }
    }

    fun removeAlarm(alarm: MusicAlarm) {
        viewModelScope.launch {
            scheduler.cancel(alarm.id)
            preferences.removeAlarm(alarm.id)
        }
    }

    fun setAutoDownload(value: AutoDownload) {
        viewModelScope.launch { preferences.setAutoDownload(value) }
    }

    private fun <T> Flow<T>.shared(initial: T): StateFlow<T> =
        stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), initial)
}
