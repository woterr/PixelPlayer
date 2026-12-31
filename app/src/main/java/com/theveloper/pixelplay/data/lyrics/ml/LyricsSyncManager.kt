package com.theveloper.pixelplay.data.lyrics.ml

import android.app.ActivityManager
import android.content.Context
import android.os.Process
import androidx.annotation.StringRes
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.jam.JamLyricsCodec
import com.theveloper.pixelplay.data.model.Lyrics
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.repository.MusicRepository
import com.theveloper.pixelplay.utils.LyricsUtils
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import timber.log.Timber

enum class LyricsSyncStep { DOWNLOADING, LOADING_AUDIO, WRITING, TIMING }

sealed interface LyricsSyncState {
    data object Idle : LyricsSyncState

    /** The models have to be downloaded first, which the user should agree to. */
    data class NeedsDownload(val song: Song, val lyrics: Lyrics?, val bytes: Long) : LyricsSyncState

    /** @param progress 0..1 within [step], or null when unknown. */
    data class Working(val songId: String, val step: LyricsSyncStep, val progress: Float?) : LyricsSyncState
    data class Done(val songId: String, val generated: Boolean) : LyricsSyncState
    data class Failed(val songId: String, @param:StringRes val messageRes: Int) : LyricsSyncState
}

class LyricsSyncResult(val song: Song, val lyrics: Lyrics, val generated: Boolean)

/**
 * Times the lyrics of a song letter by letter, or writes them first when there are none.
 * Everything runs on the device. It outlives the screen it was started from, and takes one
 * song at a time: it keeps half the processor busy for minutes.
 */
@Singleton
class LyricsSyncManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val models: LyricsModelStore,
    private val audio: SongAudioLoader,
    private val musicRepository: MusicRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null

    private val _state = MutableStateFlow<LyricsSyncState>(LyricsSyncState.Idle)
    val state: StateFlow<LyricsSyncState> = _state.asStateFlow()

    private val _results = MutableSharedFlow<LyricsSyncResult>(extraBufferCapacity = 4)
    val results: SharedFlow<LyricsSyncResult> = _results.asSharedFlow()

    @Synchronized
    fun start(song: Song, lyrics: Lyrics?, mayDownload: Boolean = false) {
        if (job?.isActive == true) return
        val generate = lyrics?.synced.isNullOrEmpty() && lyrics?.plain.isNullOrEmpty()
        val needed = if (generate) LyricsModel.entries else listOf(LyricsModel.TIMING)
        val missing = models.missing(needed)
        if (!Process.is64Bit()) {
            _state.value = LyricsSyncState.Failed(song.id, R.string.lyrics_sync_error_device)
            return
        }
        if (missing.isNotEmpty() && !mayDownload) {
            _state.value = LyricsSyncState.NeedsDownload(song, lyrics, missing.sumOf { it.bytes })
            return
        }
        fun show(step: LyricsSyncStep, progress: Float? = null) {
            _state.value = LyricsSyncState.Working(song.id, step, progress)
        }
        show(if (missing.isEmpty()) LyricsSyncStep.LOADING_AUDIO else LyricsSyncStep.DOWNLOADING)
        job = scope.launch {
            // Also what stops the work: the models cannot be interrupted, only asked in between.
            fun report(step: LyricsSyncStep, progress: Float) {
                ensureActive()
                show(step, progress)
            }
            try {
                if (missing.isNotEmpty()) models.download(missing) { report(LyricsSyncStep.DOWNLOADING, it) }
                show(LyricsSyncStep.LOADING_AUDIO)
                val samples = audio.load(song)
                requireMemory(if (generate) WRITING_MEMORY else TIMING_MEMORY)
                val engine = LyricsSyncEngine(models::file, THREADS)
                val words = if (generate) {
                    show(LyricsSyncStep.WRITING)
                    engine.write(samples) { report(LyricsSyncStep.WRITING, it) }
                } else {
                    requireNotNull(lyrics)
                }
                show(LyricsSyncStep.TIMING)
                val timed = engine.time(samples, words, generate) { report(LyricsSyncStep.TIMING, it) }
                ensureActive()
                publish(song, timed, generate)
                _state.value = LyricsSyncState.Done(song.id, generate)
            } catch (e: CancellationException) {
                _state.value = LyricsSyncState.Idle
                throw e
            } catch (e: Throwable) {
                Timber.w(e, "Lyrics sync failed")
                _state.value = LyricsSyncState.Failed(
                    song.id,
                    when (e) {
                        is LyricsSyncException -> e.messageRes
                        is IOException -> R.string.lyrics_sync_error_network
                        is OutOfMemoryError -> R.string.lyrics_sync_error_memory
                        else -> R.string.lyrics_sync_error_other
                    },
                )
            }
        }
    }

    fun cancel() {
        job?.cancel()
    }

    /** Forgets a finished, failed or unconfirmed run. */
    @Synchronized
    fun dismiss() {
        if (job?.isActive != true) _state.value = LyricsSyncState.Idle
    }

    /** @return false while they are in use. */
    @Synchronized
    fun deleteModels(): Boolean {
        if (job?.isActive == true) return false
        models.deleteAll()
        return true
    }

    /** Saved here, so that the result is kept even when no screen is left to show it. */
    private suspend fun publish(song: Song, lyrics: Lyrics, generated: Boolean) {
        val header = if (generated) "[by:PixelPlayer, written on device]\n" else ""
        val raw = header + JamLyricsCodec.encode(lyrics, letters = true)
        song.id.toLongOrNull()?.let { musicRepository.updateLyrics(it, raw) }
        // Read back as the next start of the app will, which also adds the romanization.
        _results.emit(LyricsSyncResult(song, LyricsUtils.parseLyrics(raw), generated))
    }

    private fun requireMemory(needed: Long) {
        val info = ActivityManager.MemoryInfo()
        context.getSystemService(ActivityManager::class.java).getMemoryInfo(info)
        // The models themselves stay in storage; this is what working with them takes.
        if (info.availMem - info.threshold < needed) throw LyricsSyncException(R.string.lyrics_sync_error_memory)
    }

    private companion object {
        const val THREADS = 4
        const val TIMING_MEMORY = 300L shl 20
        // Whisper is two models, used in turns.
        const val WRITING_MEMORY = 400L shl 20
    }
}
