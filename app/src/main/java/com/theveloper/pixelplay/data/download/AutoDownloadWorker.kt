package com.theveloper.pixelplay.data.download

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.theveloper.pixelplay.data.automation.AutoDownload
import com.theveloper.pixelplay.data.automation.AutomationPreferences
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.preferences.PlaylistPreferencesRepository
import com.theveloper.pixelplay.data.repository.MusicRepository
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Downloads liked songs and chosen playlists, one song at a time, on Wi-Fi only. */
@HiltWorker
class AutoDownloadWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val preferences: AutomationPreferences,
    private val music: MusicRepository,
    private val playlists: PlaylistPreferencesRepository,
    private val downloads: TrackDownloadManager,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val stopAt = System.currentTimeMillis() + MAX_RUN_MS
        wanted(preferences.autoDownload.first()).forEach { song ->
            if (downloads.isTrackDownloaded(song.title, song.artist)) return@forEach
            // Android ends a job after ten minutes; the rest goes into the next one.
            if (System.currentTimeMillis() > stopAt) return Result.retry()
            try {
                downloads.download(song)
                downloads.awaitEnd(song.title, song.artist)
            } finally {
                // Off Wi-Fi the job is cancelled, and the transfer has to stop with it.
                if (isStopped) downloads.cancelDownload(song.title, song.artist)
            }
        }
        return Result.success()
    }

    private suspend fun wanted(settings: AutoDownload): List<Song> {
        val ids = playlists.getPlaylistsOnce().filter { it.id in settings.playlistIds }.flatMap { it.songIds }
        val listed = if (ids.isEmpty()) emptyList() else music.getSongsByIds(ids.distinct()).first()
        val liked = if (settings.liked) music.getFavoriteSongsOnce() else emptyList()
        return (listed + liked).filter { it.isYouTube }.distinctBy { it.id }
    }

    private companion object {
        const val MAX_RUN_MS = 8 * 60_000L
    }
}

/** Starts the job when a song is liked or added, and twice a day for anything missed. */
@Singleton
class AutoDownloadScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val preferences: AutomationPreferences,
    private val music: MusicRepository,
    private val playlists: PlaylistPreferencesRepository,
) {
    private val wifi = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.UNMETERED)
        .setRequiresStorageNotLow(true)
        .build()

    @OptIn(FlowPreview::class)
    fun start(scope: CoroutineScope) {
        scope.launch {
            combine(
                preferences.autoDownload,
                music.getFavoriteSongIdsFlow(),
                playlists.userPlaylistsFlow,
            ) { settings, liked, all ->
                settings to (if (settings.liked) liked else emptySet()) +
                    all.filter { it.id in settings.playlistIds }.flatMap { it.songIds }
            }.distinctUntilChanged().debounce(5_000).collect { (settings, _) ->
                val work = WorkManager.getInstance(context)
                if (!settings.isOn) {
                    work.cancelUniqueWork(NOW)
                    work.cancelUniqueWork(REGULAR)
                    return@collect
                }
                work.enqueueUniqueWork(
                    NOW,
                    ExistingWorkPolicy.APPEND_OR_REPLACE,
                    OneTimeWorkRequestBuilder<AutoDownloadWorker>().setConstraints(wifi).build(),
                )
                work.enqueueUniquePeriodicWork(
                    REGULAR,
                    ExistingPeriodicWorkPolicy.KEEP,
                    PeriodicWorkRequestBuilder<AutoDownloadWorker>(12, TimeUnit.HOURS)
                        .setInitialDelay(12, TimeUnit.HOURS)
                        .setConstraints(wifi)
                        .build(),
                )
            }
        }
    }

    private companion object {
        const val NOW = "auto_download_now"
        const val REGULAR = "auto_download_regular"
    }
}
