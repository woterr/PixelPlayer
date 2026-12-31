package com.theveloper.pixelplay.presentation.screens

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.youtube.sync.YouTubeLibrarySync.Status
import com.theveloper.pixelplay.presentation.viewmodel.YouTubeSettingsViewModel

@Composable
internal fun YouTubeSyncSettings(viewModel: YouTubeSettingsViewModel, isNew: Boolean) {
    val syncLibrary by viewModel.syncLibrary.collectAsStateWithLifecycle()
    val syncHistory by viewModel.syncHistory.collectAsStateWithLifecycle()
    val status by viewModel.syncStatus.collectAsStateWithLifecycle()

    SwitchSettingItem(
        isNew = isNew,
        title = stringResource(R.string.youtube_sync_library),
        subtitle = stringResource(R.string.youtube_sync_library_text),
        checked = syncLibrary,
        onCheckedChange = viewModel::setSyncLibrary,
        leadingIcon = { Icon(Icons.Rounded.Sync, null, tint = MaterialTheme.colorScheme.secondary) },
    )
    if (syncLibrary) {
        SettingsItem(
            title = stringResource(R.string.youtube_sync_now),
            subtitle = stringResource(
                when (status) {
                    Status.IDLE -> R.string.youtube_sync_idle
                    Status.RUNNING -> R.string.youtube_sync_running
                    Status.DONE -> R.string.youtube_sync_done
                    Status.SIGNED_OUT -> R.string.youtube_sync_signed_out
                    Status.FAILED -> R.string.youtube_sync_failed
                }
            ),
            leadingIcon = { Icon(Icons.Rounded.Sync, null, tint = MaterialTheme.colorScheme.secondary) },
            onClick = viewModel::syncNow,
        )
    }
    SwitchSettingItem(
        title = stringResource(R.string.youtube_sync_history),
        subtitle = stringResource(R.string.youtube_sync_history_text),
        checked = syncHistory,
        onCheckedChange = viewModel::setSyncHistory,
        leadingIcon = { Icon(Icons.Rounded.History, null, tint = MaterialTheme.colorScheme.secondary) },
    )
}
