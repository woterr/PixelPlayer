package com.theveloper.pixelplay.data.youtube.sync

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.theveloper.pixelplay.data.preferences.PlaylistPreferencesRepository
import com.theveloper.pixelplay.data.repository.MusicRepository
import com.theveloper.pixelplay.data.youtube.YtMusicPreferences
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

@HiltWorker
class YouTubeSyncWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val sync: YouTubeLibrarySync,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = when {
        sync.sync() -> Result.success()
        runAttemptCount < 3 -> Result.retry()
        else -> Result.failure()
    }
}

/** Syncs soon after a like or a playlist change, and every few hours for changes made on YouTube. */
@Singleton
class YouTubeSyncScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val preferences: YtMusicPreferences,
    private val music: MusicRepository,
    private val playlists: PlaylistPreferencesRepository,
) {
    private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    @OptIn(FlowPreview::class)
    fun start(scope: CoroutineScope) {
        scope.launch {
            combine(
                combine(preferences.syncLibrary, preferences.connection.map { it.isConnected }) { on, connected -> on && connected },
                music.getFavoriteSongIdsFlow(),
                playlists.userPlaylistsFlow.map { all -> all.map { it.id to it.songIds } },
            ) { on, likes, lists -> Triple(on, likes, lists) }
                .distinctUntilChanged()
                .debounce(15_000)
                .collect { (on, _, _) ->
                    val work = WorkManager.getInstance(context)
                    if (!on) {
                        work.cancelUniqueWork(NOW)
                        work.cancelUniqueWork(REGULAR)
                        return@collect
                    }
                    syncNow()
                    work.enqueueUniquePeriodicWork(
                        REGULAR,
                        ExistingPeriodicWorkPolicy.KEEP,
                        PeriodicWorkRequestBuilder<YouTubeSyncWorker>(6, TimeUnit.HOURS)
                            .setInitialDelay(6, TimeUnit.HOURS)
                            .setConstraints(online)
                            .build(),
                    )
                }
        }
    }

    fun syncNow() {
        WorkManager.getInstance(context).enqueueUniqueWork(
            NOW,
            ExistingWorkPolicy.APPEND_OR_REPLACE,
            OneTimeWorkRequestBuilder<YouTubeSyncWorker>()
                .setConstraints(online)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
                .build(),
        )
    }

    private companion object {
        const val NOW = "youtube_sync_now"
        const val REGULAR = "youtube_sync_regular"
    }
}
