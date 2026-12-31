package com.theveloper.pixelplay.data.automation

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.ZonedDateTime
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

/** What happens while one Bluetooth device, such as the car or a pair of earbuds, is connected. */
@Serializable
data class DeviceProfile(
    @SerialName("address") val address: String,
    @SerialName("name") val name: String,
    /** Null leaves the player alone. */
    @SerialName("autoplay") val autoplay: MusicSource? = null,
    /** Name of an equalizer preset; null keeps the usual sound. */
    @SerialName("eqPreset") val eqPreset: String? = null,
)

@Serializable
data class MusicAlarm(
    @SerialName("id") val id: Int,
    @SerialName("hour") val hour: Int,
    @SerialName("minute") val minute: Int,
    /** 1 is Monday. Empty rings once. */
    @SerialName("days") val days: Set<Int> = emptySet(),
    @SerialName("source") val source: MusicSource = MusicSource(MusicSource.Kind.FAVORITES),
    @SerialName("volumePercent") val volumePercent: Int = 60,
    @SerialName("enabled") val enabled: Boolean = true,
) {
    /** Built from the wall clock, so 7:00 stays 7:00 when daylight saving time changes. */
    fun nextRing(now: ZonedDateTime): ZonedDateTime {
        val time = LocalTime.of(hour, minute)
        return (0L..7L).map { now.toLocalDate().plusDays(it).atTime(time).atZone(now.zone) }
            .first { it.isAfter(now) && (days.isEmpty() || DayOfWeek.from(it).value in days) }
    }
}

data class AutoDownload(val liked: Boolean = false, val playlistIds: Set<String> = emptySet()) {
    val isOn: Boolean get() = liked || playlistIds.isNotEmpty()
}

@Singleton
class AutomationPreferences @Inject constructor(private val dataStore: DataStore<Preferences>) {
    val devices: Flow<List<DeviceProfile>> = list(DEVICES, DeviceProfile.serializer())
    val alarms: Flow<List<MusicAlarm>> = list(ALARMS, MusicAlarm.serializer())
    val autoDownload: Flow<AutoDownload> = dataStore.data
        .map { AutoDownload(it[DOWNLOAD_LIKED] ?: false, it[DOWNLOAD_PLAYLISTS].orEmpty()) }
        .distinctUntilChanged()

    suspend fun saveDevice(profile: DeviceProfile) =
        change(DEVICES, DeviceProfile.serializer()) { all -> all.filterNot { it.address == profile.address } + profile }

    suspend fun removeDevice(address: String) =
        change(DEVICES, DeviceProfile.serializer()) { all -> all.filterNot { it.address == address } }

    suspend fun alarm(id: Int): MusicAlarm? = alarms.first().find { it.id == id }

    suspend fun saveAlarm(alarm: MusicAlarm) = change(ALARMS, MusicAlarm.serializer()) { all ->
        (all.filterNot { it.id == alarm.id } + alarm).sortedBy { it.hour * 60 + it.minute }
    }

    suspend fun removeAlarm(id: Int) = change(ALARMS, MusicAlarm.serializer()) { all -> all.filterNot { it.id == id } }

    suspend fun setAutoDownload(value: AutoDownload) {
        dataStore.edit {
            it[DOWNLOAD_LIKED] = value.liked
            it[DOWNLOAD_PLAYLISTS] = value.playlistIds
        }
    }

    private fun <T> list(key: Preferences.Key<String>, serializer: KSerializer<T>): Flow<List<T>> =
        dataStore.data.map { decode(it[key], serializer) }.distinctUntilChanged()

    private suspend fun <T> change(key: Preferences.Key<String>, serializer: KSerializer<T>, edit: (List<T>) -> List<T>) {
        dataStore.edit {
            it[key] = automationJson.encodeToString(ListSerializer(serializer), edit(decode(it[key], serializer)))
        }
    }

    private fun <T> decode(text: String?, serializer: KSerializer<T>): List<T> =
        text?.let { runCatching { automationJson.decodeFromString(ListSerializer(serializer), it) }.getOrNull() }.orEmpty()

    private companion object {
        val DEVICES = stringPreferencesKey("automation_devices")
        val ALARMS = stringPreferencesKey("automation_alarms")
        val DOWNLOAD_LIKED = booleanPreferencesKey("automation_download_liked")
        val DOWNLOAD_PLAYLISTS = stringSetPreferencesKey("automation_download_playlists")
    }
}
