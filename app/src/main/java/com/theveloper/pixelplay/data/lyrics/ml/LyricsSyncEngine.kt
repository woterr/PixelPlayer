package com.theveloper.pixelplay.data.lyrics.ml

import androidx.annotation.StringRes
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.model.Lyrics
import com.theveloper.pixelplay.data.model.SyncedLine
import java.io.File

/** A failure with a message for the user. */
class LyricsSyncException(@param:StringRes val messageRes: Int) : Exception()

/**
 * The two on-device steps, one model in memory at a time: Whisper writes the words when
 * there are none, and the acoustic model places every letter in the song.
 */
internal class LyricsSyncEngine(private val model: (LyricsModel, String) -> File, private val threads: Int) {

    fun write(audio: FloatArray, onProgress: (Float) -> Unit): Lyrics {
        val lines = WhisperTranscriber(
            encoder = model(LyricsModel.WRITING, "whisper-encoder.onnx"),
            decoder = model(LyricsModel.WRITING, "whisper-decoder.onnx"),
            vocabulary = model(LyricsModel.WRITING, "whisper-vocab.json"),
            config = model(LyricsModel.WRITING, "whisper-config.json"),
            threads = threads,
        ).use { it.transcribe(audio, onProgress) }
        if (lines.isEmpty()) throw LyricsSyncException(R.string.lyrics_sync_error_no_vocals)
        return Lyrics(synced = lines.map { SyncedLine(it.startMs, it.text) })
    }

    /** @param generated lines that cannot be heard are then dropped as made up. */
    fun time(audio: FloatArray, lyrics: Lyrics, generated: Boolean, onProgress: (Float) -> Unit): Lyrics {
        val vocabulary = model(LyricsModel.TIMING, "ctc-tokens.txt").useLines(block = CtcVocabulary::parse)
        val timer = LyricsTimer(lyrics, vocabulary)
        if (timer.tokens.isEmpty()) throw LyricsSyncException(R.string.lyrics_sync_error_script)
        val emissions = CtcAcousticModel(model(LyricsModel.TIMING, "ctc.onnx"), threads).use {
            it.listen(audio, vocabulary, timer.columns, onProgress)
        }
        val alignment = CtcAligner.align(emissions, timer.tokens, timer.lineStarts())
            ?: throw LyricsSyncException(R.string.lyrics_sync_error_mismatch)
        if (!generated) {
            if (alignment.confidence < WRONG_LYRICS) throw LyricsSyncException(R.string.lyrics_sync_error_mismatch)
            return Lyrics(synced = timer.apply(alignment), areFromRemote = lyrics.areFromRemote)
        }
        if (alignment.confidence < UNINTELLIGIBLE) throw LyricsSyncException(R.string.lyrics_sync_error_unintelligible)
        val confidence = timer.lineConfidence(alignment)
        val lines = timer.apply(alignment) { confidence[it] >= MADE_UP_LINE }
        if (lines.isEmpty()) throw LyricsSyncException(R.string.lyrics_sync_error_no_vocals)
        return Lyrics(synced = lines)
    }

    private companion object {
        // Measured on 12 songs: right lyrics scored -0.05 to -4.1, the one failed alignment -8.4.
        const val WRONG_LYRICS = -6f
        // Written songs scored -0.05 to -6.7, the one without a single right word -7.3. In lines
        // below -7.5 one word in eight was right, just above it more than one in three.
        const val UNINTELLIGIBLE = -7f
        const val MADE_UP_LINE = -7.5f
    }
}
