package com.theveloper.pixelplay.data.automation

import android.app.AlarmManager
import android.app.PendingIntent
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import com.theveloper.pixelplay.MainActivity
import com.theveloper.pixelplay.data.service.MusicService
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.ZonedDateTime
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import timber.log.Timber

/** Starts the music service, which plays [source]. */
internal fun Context.startAutomation(action: String, source: MusicSource?, fill: Intent.() -> Unit = {}) {
    val intent = Intent(this, MusicService::class.java)
        .setAction(action)
        .putExtra(AutomationPlayer.EXTRA_SOURCE, source?.encode())
        .apply(fill)
    runCatching { ContextCompat.startForegroundService(this, intent) }
        .onFailure { Timber.w(it, "Android did not allow music to start") }
}

private fun BroadcastReceiver.inBackground(block: suspend () -> Unit) {
    val pending = goAsync()
    CoroutineScope(Dispatchers.Default).launch {
        try {
            block()
        } finally {
            pending.finish()
        }
    }
}

/** Android wakes the app when a paired device connects, even when it is not running. */
@AndroidEntryPoint
class BluetoothConnectReceiver : BroadcastReceiver() {
    @Inject lateinit var preferences: AutomationPreferences

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != BluetoothDevice.ACTION_ACL_CONNECTED) return
        val device = IntentCompat.getParcelableExtra(intent, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        val address = device?.address ?: return
        inBackground {
            val profile = preferences.devices.first().find { it.address == address } ?: return@inBackground
            val source = profile.autoplay ?: return@inBackground
            context.startAutomation(AutomationPlayer.ACTION_PLAY_ON_DEVICE, source) {
                putExtra(AutomationPlayer.EXTRA_DEVICE, address)
                putExtra(AutomationPlayer.EXTRA_DEVICE_NAME, profile.name)
            }
        }
    }
}

@AndroidEntryPoint
class MusicAlarmReceiver : BroadcastReceiver() {
    @Inject lateinit var preferences: AutomationPreferences
    @Inject lateinit var scheduler: MusicAlarmScheduler

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != MusicAlarmScheduler.ACTION_RING) {
            // Restarts, updates and clock changes all drop or shift alarms.
            inBackground { scheduler.scheduleAll() }
            return
        }
        val id = intent.getIntExtra(MusicAlarmScheduler.EXTRA_ID, -1)
        inBackground {
            val alarm = preferences.alarm(id) ?: return@inBackground
            val snoozed = intent.getBooleanExtra(MusicAlarmScheduler.EXTRA_SNOOZED, false)
            if (!alarm.enabled && !snoozed) return@inBackground
            context.startAutomation(AutomationPlayer.ACTION_RING, alarm.source) {
                putExtra(MusicAlarmScheduler.EXTRA_ID, id)
                putExtra(AutomationPlayer.EXTRA_VOLUME, alarm.volumePercent)
            }
            if (alarm.days.isEmpty()) preferences.saveAlarm(alarm.copy(enabled = false)) else scheduler.schedule(alarm)
        }
    }
}

@Singleton
class MusicAlarmScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val preferences: AutomationPreferences,
) {
    private val alarms = context.getSystemService(AlarmManager::class.java)

    suspend fun scheduleAll() = preferences.alarms.first().forEach(::schedule)

    fun schedule(alarm: MusicAlarm) {
        if (!alarm.enabled) return cancel(alarm.id)
        ring(alarm.nextRing(ZonedDateTime.now()).toInstant().toEpochMilli(), alarm.id, snoozed = false)
    }

    fun snooze(id: Int) = ring(System.currentTimeMillis() + SNOOZE_MS, id, snoozed = true)

    fun cancel(id: Int) {
        alarms.cancel(intent(id, snoozed = false))
        alarms.cancel(intent(id, snoozed = true))
    }

    /** An alarm clock entry also rings in battery saver, and Android shows it on the lock screen. */
    private fun ring(at: Long, id: Int, snoozed: Boolean) {
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        runCatching { alarms.setAlarmClock(AlarmManager.AlarmClockInfo(at, open), intent(id, snoozed)) }
            .onFailure { Timber.w(it, "Alarms are not allowed for this app") }
    }

    private fun intent(id: Int, snoozed: Boolean) = PendingIntent.getBroadcast(
        context,
        id * 2 + if (snoozed) 1 else 0,
        Intent(context, MusicAlarmReceiver::class.java)
            .setAction(ACTION_RING)
            .putExtra(EXTRA_ID, id)
            .putExtra(EXTRA_SNOOZED, snoozed),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    companion object {
        const val ACTION_RING = "com.theveloper.pixelplay.ALARM_DUE"
        const val EXTRA_ID = "alarm_id"
        const val EXTRA_SNOOZED = "snoozed"
        private const val SNOOZE_MS = 9 * 60_000L
    }
}
