package com.theveloper.pixelplay.data.jam

import com.theveloper.pixelplay.data.model.Lyrics
import com.theveloper.pixelplay.data.model.SyncedLine
import com.theveloper.pixelplay.utils.LyricsUtils

/**
 * Compact LRC representation shared through a Jam. Enhanced LRC keeps word
 * timings, so a client that computed word-level data can hand it to everyone
 * else without a second serialization format.
 */
object JamLyricsCodec {
    /**
     * @param letters keeps the timing of every letter. That is several times longer, and only
     * this app reads it, so it is for our own database: not for a Jam or for audio files.
     */
    fun encode(lyrics: Lyrics, letters: Boolean = false): String {
        val synced = lyrics.synced.orEmpty()
        if (synced.isNotEmpty()) {
            return synced.joinToString("\n") { encodeLine(it, letters) }
        }
        return lyrics.plain.orEmpty().joinToString("\n")
    }

    fun decode(lrc: String): Lyrics? {
        if (lrc.isBlank()) return null
        val parsed = runCatching { LyricsUtils.parseLyrics(lrc) }.getOrNull() ?: return null
        return parsed.takeIf { !it.synced.isNullOrEmpty() || !it.plain.isNullOrEmpty() }
    }

    fun quality(lyrics: Lyrics): JamLyricsQuality = when {
        lyrics.synced.orEmpty().any { !it.words.isNullOrEmpty() } -> JamLyricsQuality.WORD_ESTIMATED
        !lyrics.synced.isNullOrEmpty() -> JamLyricsQuality.LINE
        !lyrics.plain.isNullOrEmpty() -> JamLyricsQuality.PLAIN
        else -> JamLyricsQuality.PLAIN
    }

    private fun encodeLine(line: SyncedLine, withLetters: Boolean): String {
        val base = "[${timestamp(line.time)}]"
        val words = line.words.orEmpty()
        if (words.isEmpty()) return base + line.line
        return buildString {
            append(base)
            words.forEachIndexed { index, word ->
                if (index > 0 && word.startsNewWord) append(' ')
                val letters = word.letters?.takeIf { withLetters && it.size == word.word.length }
                if (letters == null) {
                    append('<').append(timestamp(word.time)).append('>').append(word.word)
                } else {
                    // One tag per letter, then a closing one, as enhanced LRC marks an end.
                    // Accents, vowel signs and punctuation stay with the letter before them.
                    word.word.forEachIndexed { at, char ->
                        if (at == 0 || (char.isLetterOrDigit() && letters[at] != letters[at - 1])) {
                            append('<').append(timestamp(word.time + letters[at])).append('>')
                        }
                        append(char)
                    }
                    append('<').append(timestamp(word.time + word.durationMs)).append('>')
                }
            }
        }
    }

    private fun timestamp(ms: Int): String {
        val safe = ms.coerceAtLeast(0)
        val minutes = safe / 60_000
        val seconds = (safe % 60_000) / 1_000
        val centis = (safe % 1_000) / 10
        return "%02d:%02d.%02d".format(java.util.Locale.ROOT, minutes, seconds, centis)
    }
}
