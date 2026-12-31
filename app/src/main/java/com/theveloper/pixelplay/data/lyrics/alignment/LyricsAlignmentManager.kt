package com.theveloper.pixelplay.data.lyrics.alignment

import android.content.Context
import android.net.Uri
import com.theveloper.pixelplay.data.model.Lyrics
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.preferences.FeatureFlagsRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * On-device word timing. The line timings are already present (provider LRC or
 * tap-to-sync); this pass only places words inside each line using the vocal
 * onsets detected from the decoded audio.
 */
@Singleton
class LyricsAlignmentManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val featureFlags: FeatureFlagsRepository,
) {
    suspend fun align(song: Song, lyrics: Lyrics): Result<Lyrics> = withContext(Dispatchers.Default) {
        runCatching {
            if (!featureFlags.lyricsWordAlignment.first()) {
                error("Word timing is disabled in settings")
            }
            val synced = lyrics.synced?.takeIf { it.isNotEmpty() }
                ?: error("Line-timed lyrics are required before word timing")
            if (synced.all { !it.words.isNullOrEmpty() }) return@runCatching lyrics

            val uri = resolveAudioUri(song)
                ?: error("Word timing currently supports local audio files")
            val clip = ClipPcmDecoder.decode(context, uri).getOrThrow()
            val mono16k = PcmUtils.resampleLinear(clip.samples, clip.sampleRate, 16_000)
            val onsets = OnsetDetector.detectOnsets(mono16k, 16_000)
            if (onsets.isEmpty()) error("No vocal onsets were detected in this track")

            WordTimingSynthesizer.synthesize(
                lyrics = lyrics,
                onsetsForLine = { _, start, end ->
                    onsets.filter { it >= start && it < end }
                },
            )
        }
    }

    private fun resolveAudioUri(song: Song): Uri? {
        val raw = song.contentUriString
        val uri = raw.takeIf { it.isNotBlank() }?.let(Uri::parse)
        if (uri != null) {
            return when (uri.scheme?.lowercase()) {
                "content", "file" -> uri
                null -> uri
                else -> null
            }
        }
        val path = song.path.takeIf { it.isNotBlank() } ?: return null
        val file = File(path)
        return if (file.exists()) Uri.fromFile(file) else null
    }
}
