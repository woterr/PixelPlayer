package com.theveloper.pixelplay.data.automation

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.media3.common.Player
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.equalizer.EqualizerManager
import com.theveloper.pixelplay.data.equalizer.EqualizerPreset
import com.theveloper.pixelplay.data.preferences.EqualizerPreferencesRepository
import com.theveloper.pixelplay.data.service.MusicService
import com.theveloper.pixelplay.data.service.player.DualPlayerEngine
import com.theveloper.pixelplay.utils.MediaItemBuilder
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber

/** Runs inside the music service: plays for alarms and connecting devices, and applies device sound. */
class AutomationPlayer @Inject constructor(
    @ApplicationContext private val context: Context,
    private val engine: DualPlayerEngine,
    private val loader: MusicSourceLoader,
    private val preferences: AutomationPreferences,
    private val scheduler: MusicAlarmScheduler,
    private val equalizer: EqualizerManager,
    private val equalizerPreferences: EqualizerPreferencesRepository,
) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private var ringtone: MediaPlayer? = null
    private var ringing: Job? = null
    private var soundOf: String? = null
    private var deviceCallback: AudioDeviceCallback? = null

    fun handles(action: String?): Boolean = action in ACTIONS

    /** The fallback sound plays outside the player, and stops with the service. */
    val isRinging: Boolean get() = ringtone != null

    /** Returns once the music plays, or once it is clear that it will not. */
    suspend fun handle(intent: Intent, scope: CoroutineScope, onRingingEnded: () -> Unit) {
        val source = MusicSource.decode(intent.getStringExtra(EXTRA_SOURCE)) ?: MusicSource()
        val alarmId = intent.getIntExtra(MusicAlarmScheduler.EXTRA_ID, -1)
        when (intent.action) {
            ACTION_PLAY_ON_DEVICE -> {
                // Whatever already plays just moves over to the device.
                if (engine.masterPlayer.isPlaying) return
                val address = intent.getStringExtra(EXTRA_DEVICE).orEmpty()
                val name = intent.getStringExtra(EXTRA_DEVICE_NAME).orEmpty()
                // Connected is not ready: starting now would play from the phone's speaker.
                val ready = withTimeoutOrNull(DEVICE_READY_MS) {
                    while (outputs().none { it.matches(address, name) }) delay(300)
                    true
                }
                if (ready == true && !engine.masterPlayer.isPlaying) play(source)
            }
            ACTION_RING -> {
                showAlarm(alarmId)
                // The phone must not fall asleep again while the first song is still loading.
                context.getSystemService(PowerManager::class.java)
                    .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PixelPlayer:alarm")
                    .acquire(RESTORE_MS + START_MS + FADE_IN_MS)
                val target = (audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC) *
                    intent.getIntExtra(EXTRA_VOLUME, 60) / 100f).roundToInt().coerceAtLeast(1)
                audio.setStreamVolume(AudioManager.STREAM_MUSIC, 1, 0)
                val started = play(source)
                if (!started) ringLoud()
                ringing?.cancel()
                ringing = scope.launch {
                    for (level in 1..target) {
                        audio.setStreamVolume(AudioManager.STREAM_MUSIC, level, 0)
                        delay(FADE_IN_MS / target)
                    }
                    if (!started) {
                        delay(MAX_RING_MS)
                        stopRinging()
                        onRingingEnded()
                    }
                }
            }
            ACTION_ALARM_STOP, ACTION_ALARM_SNOOZE -> {
                stopRinging()
                engine.masterPlayer.pause()
                if (intent.action == ACTION_ALARM_SNOOZE) scheduler.snooze(alarmId)
            }
        }
    }

    private suspend fun play(source: MusicSource): Boolean {
        val player = engine.masterPlayer
        val songs = loader.songs(source)
        if (songs.isNotEmpty()) {
            player.setMediaItems(songs.map(MediaItemBuilder::build), 0, 0L)
        } else {
            // Also the fallback for an empty or deleted playlist. The service puts the last
            // queue back when it starts, which takes a moment.
            withTimeoutOrNull(RESTORE_MS) { while (player.mediaItemCount == 0) delay(100) }
            if (player.mediaItemCount == 0) return false
        }
        if (player.playbackState == Player.STATE_ENDED) player.seekToDefaultPosition(0)
        player.prepare()
        player.play()
        return withTimeoutOrNull(START_MS) {
            while (!engine.masterPlayer.isPlaying) delay(200)
            true
        } ?: false
    }

    /** No connection and nothing stored must not mean oversleeping. */
    private fun ringLoud() {
        engine.masterPlayer.pause()
        val sound = RingtoneManager.getActualDefaultRingtoneUri(context, RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
        ringtone?.release()
        ringtone = runCatching {
            MediaPlayer().apply {
                setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
                setDataSource(context, sound)
                isLooping = true
                prepare()
                start()
            }
        }.onFailure { Timber.w(it, "The fallback alarm sound failed too") }.getOrNull()
    }

    private fun stopRinging() {
        ringing?.cancel()
        ringing = null
        ringtone?.release()
        ringtone = null
        notifications.cancel(ALARM_NOTIFICATION)
    }

    private fun showAlarm(id: Int) {
        notifications.createNotificationChannel(
            // The music is the sound.
            NotificationChannel(ALARM_CHANNEL, context.getString(R.string.alarm_title), NotificationManager.IMPORTANCE_HIGH)
                .apply { setSound(null, null) }
        )
        fun action(name: String) = PendingIntent.getForegroundService(
            context,
            name.hashCode(),
            Intent(context, MusicService::class.java).setAction(name).putExtra(MusicAlarmScheduler.EXTRA_ID, id),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        notifications.notify(
            ALARM_NOTIFICATION,
            NotificationCompat.Builder(context, ALARM_CHANNEL)
                .setSmallIcon(R.drawable.monochrome_player)
                .setContentTitle(context.getString(R.string.alarm_title))
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .addAction(0, context.getString(R.string.alarm_snooze), action(ACTION_ALARM_SNOOZE))
                .addAction(0, context.getString(R.string.alarm_stop), action(ACTION_ALARM_STOP))
                .setDeleteIntent(action(ACTION_ALARM_STOP))
                .build(),
        )
    }

    /** Call when the usual equalizer settings are in place. Reports connected devices right away. */
    fun watchDevices(scope: CoroutineScope) {
        val callback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(added: Array<AudioDeviceInfo>) = update()
            override fun onAudioDevicesRemoved(removed: Array<AudioDeviceInfo>) = update()
            private fun update() {
                scope.launch { applySound() }
            }
        }
        deviceCallback = callback
        audio.registerAudioDeviceCallback(callback, null)
        scope.launch { preferences.devices.collect { applySound() } }
    }

    fun release() {
        stopRinging()
        deviceCallback?.let(audio::unregisterAudioDeviceCallback)
        deviceCallback = null
    }

    private suspend fun applySound() {
        val connected = outputs()
        val profile = preferences.devices.first()
            .find { profile -> profile.eqPreset != null && connected.any { it.matches(profile.address, profile.name) } }
        val wanted = profile?.eqPreset
        if (wanted == soundOf) return
        soundOf = wanted
        if (wanted == null) {
            restoreUsualSound()
            return
        }
        val preset = equalizerPreferences.customPresetsFlow.first().find { it.name == wanted }
            ?: EqualizerPreset.fromName(wanted)
        // Not written to the settings, so the usual sound is still there afterwards.
        equalizer.setEnabled(true)
        equalizer.applyPreset(preset)
        engine.getAudioSessionId().takeIf { it != 0 }?.let { equalizer.attachToAudioSessionIfNeeded(it) }
    }

    private suspend fun restoreUsualSound() = with(equalizerPreferences) {
        equalizer.restoreState(
            equalizerEnabledFlow.first(), equalizerPresetFlow.first(), equalizerCustomBandsFlow.first(),
            bassBoostEnabledFlow.first(), bassBoostStrengthFlow.first(),
            virtualizerEnabledFlow.first(), virtualizerStrengthFlow.first(),
            loudnessEnhancerEnabledFlow.first(), loudnessEnhancerStrengthFlow.first(),
        )
        equalizer.setEnabled(equalizerEnabledFlow.first())
    }

    private fun outputs(): List<AudioDeviceInfo> = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        .filter { it.type in BLUETOOTH_TYPES }

    /** Newer Android versions hide parts of the address from some apps, so the name counts too. */
    private fun AudioDeviceInfo.matches(address: String, name: String): Boolean =
        this.address.equals(address, ignoreCase = true) || (name.isNotEmpty() && productName.toString() == name)

    companion object {
        const val ACTION_PLAY_ON_DEVICE = "com.theveloper.pixelplay.PLAY_ON_DEVICE"
        const val ACTION_RING = "com.theveloper.pixelplay.ALARM_RING"
        const val ACTION_ALARM_STOP = "com.theveloper.pixelplay.ALARM_STOP"
        const val ACTION_ALARM_SNOOZE = "com.theveloper.pixelplay.ALARM_SNOOZE"
        const val EXTRA_SOURCE = "source"
        const val EXTRA_DEVICE = "device"
        const val EXTRA_DEVICE_NAME = "device_name"
        const val EXTRA_VOLUME = "volume"

        private val ACTIONS = setOf(ACTION_PLAY_ON_DEVICE, ACTION_RING, ACTION_ALARM_STOP, ACTION_ALARM_SNOOZE)
        private val BLUETOOTH_TYPES = setOf(
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_BLE_SPEAKER,
            AudioDeviceInfo.TYPE_HEARING_AID,
        )
        private const val ALARM_CHANNEL = "music_alarm"
        private const val ALARM_NOTIFICATION = 7302
        private const val DEVICE_READY_MS = 20_000L
        private const val RESTORE_MS = 5_000L
        private const val START_MS = 20_000L
        private const val FADE_IN_MS = 30_000L
        private const val MAX_RING_MS = 10 * 60_000L
    }
}
