package com.theveloper.pixelplay.data.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import androidx.core.content.IntentCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import com.theveloper.pixelplay.BuildConfig
import com.theveloper.pixelplay.R
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import timber.log.Timber

/** Hears how an installation went, and from the new version that it is in place. */
@AndroidEntryPoint
class UpdateInstallReceiver : BroadcastReceiver() {
    @Inject lateinit var updater: AppUpdater
    @Inject lateinit var notifications: UpdateNotifications

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            if (updater.isSupported) {
                notifications.show(
                    title = context.getString(R.string.update_done_title, BuildConfig.VERSION_NAME),
                    text = context.getString(R.string.update_done_text),
                    tap = notifications.openApp(),
                )
            }
            return
        }
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java) ?: return
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                // Android blocks screens opened from the background.
                if (ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                    context.startActivity(confirm)
                } else {
                    notifications.show(
                        title = context.getString(R.string.update_ready_title, intent.getStringExtra(EXTRA_VERSION).orEmpty()),
                        text = context.getString(R.string.update_ready_text),
                        tap = PendingIntent.getActivity(
                            context, 1, confirm, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                        ),
                    )
                }
            }
            PackageInstaller.STATUS_SUCCESS -> Unit
            else -> {
                Timber.w("Update not installed: %d %s", status, intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE))
                updater.onInstallStopped(declined = status == PackageInstaller.STATUS_FAILURE_ABORTED)
            }
        }
    }

    companion object {
        const val EXTRA_VERSION = "version"
    }
}
