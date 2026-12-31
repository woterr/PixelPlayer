package com.theveloper.pixelplay.data.update

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.ConnectivityManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.theveloper.pixelplay.MainActivity
import com.theveloper.pixelplay.R
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first

/**
 * Looks for a new version once a day. It is installed right away when that disturbs nobody:
 * on Wi-Fi, with the app closed and no music playing. Otherwise a notification offers it.
 */
@HiltWorker
class UpdateWorker @AssistedInject constructor(
    @Assisted private val context: Context,
    @Assisted params: WorkerParameters,
    private val updater: AppUpdater,
    private val notifications: UpdateNotifications,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val update = updater.check() ?: return Result.success()
        val unattended = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            updater.automatic.first() && updater.canInstall() && onWifi() && isIdle()
        if (unattended && updater.install(update)) return Result.success()
        notifications.show(
            title = context.getString(R.string.update_available_title, update.versionName),
            text = context.getString(R.string.update_available_text),
            tap = notifications.openApp(),
        )
        return Result.success()
    }

    private fun onWifi() = !context.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered

    private fun isIdle() = !context.getSystemService(AudioManager::class.java).isMusicActive &&
        !ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)

    companion object {
        fun schedule(context: Context) {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "app_update",
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<UpdateWorker>(1, TimeUnit.DAYS)
                    .setInitialDelay(6, TimeUnit.HOURS)
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                    .build(),
            )
        }
    }
}

@Singleton
class UpdateNotifications @Inject constructor(@ApplicationContext private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    fun openApp(): PendingIntent = PendingIntent.getActivity(
        context,
        0,
        Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    fun show(title: String, text: String, tap: PendingIntent) {
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.update_channel), NotificationManager.IMPORTANCE_LOW)
        )
        manager.notify(
            NOTIFICATION_ID,
            NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle(title)
                .setContentText(text)
                .setContentIntent(tap)
                .setAutoCancel(true)
                .build(),
        )
    }

    private companion object {
        const val CHANNEL = "app_updates"
        const val NOTIFICATION_ID = 7301
    }
}
