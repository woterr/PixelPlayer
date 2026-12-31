package com.theveloper.pixelplay.data.lyrics.alignment

import com.theveloper.pixelplay.data.model.Lyrics
import com.theveloper.pixelplay.data.model.SyncedLine
import com.theveloper.pixelplay.data.model.SyncedWord
import kotlin.math.roundToInt

/**
 * Builds word-level timings inside an existing line timing.
 *
 * The important design choice: we do not need ASR to get word-level lyrics for
 * a line-timed song. The line boundaries are already known; onsets detected in
 * the vocal band tell us where syllables begin, and the lyric text tells us how
 * many syllables each word owns. That is dramatically more robust for sung
 * vocals than transcribing the whole track.
 */
object WordTimingSynthesizer {

    private const val DEFAULT_LAST_LINE_MS = 5_000
    private const val MIN_WORD_DURATION_MS = 60

    fun synthesizeLine(
        lineStartMs: Int,
        lineEndMs: Int,
        line: String,
        onsetsMs: List<Long>,
    ): List<SyncedWord> {
        val tokens = line.trim()
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }
        if (tokens.isEmpty()) return emptyList()

        val start = lineStartMs.coerceAtLeast(0)
        val end = lineEndMs.coerceAtLeast(start + 250)
        val duration = (end - start).coerceAtLeast(250)

        val syllables = tokens.map(::estimateSyllables).map { it.coerceAtLeast(1) }
        val totalSyllables = syllables.sum().coerceAtLeast(1)

        val usableOnsets = onsetsMs
            .asSequence()
            .filter { it >= start - 60L && it <= end + 60L }
            .sorted()
            .toList()

        var cumulative = 0
        val rawStarts = tokens.mapIndexed { index, _ ->
            val before = cumulative
            cumulative += syllables[index]
            val fraction = before.toFloat() / totalSyllables.toFloat()
            val target = start + (fraction * duration).roundToInt()
            when {
                index == 0 -> start
                usableOnsets.isEmpty() -> target
                else -> nearestOnset(usableOnsets, target)
            }
        }

        val starts = rawStarts.toMutableList()
        for (i in 1 until starts.size) {
            val minimum = starts[i - 1] + MIN_WORD_DURATION_MS
            if (starts[i] < minimum) starts[i] = minimum
        }
        for (i in starts.indices) {
            if (starts[i] > end - MIN_WORD_DURATION_MS) {
                starts[i] = (end - MIN_WORD_DURATION_MS).coerceAtLeast(start)
            }
        }
        for (i in 1 until starts.size) {
            if (starts[i] <= starts[i - 1]) {
                starts[i] = (starts[i - 1] + MIN_WORD_DURATION_MS).coerceAtMost(end)
            }
        }

        return tokens.mapIndexed { index, token ->
            val wordStart = starts[index]
            val wordEnd = if (index + 1 < starts.size) starts[index + 1] else end
            SyncedWord(
                time = wordStart,
                word = token,
                startsNewWord = true,
                durationMs = (wordEnd - wordStart).coerceAtLeast(MIN_WORD_DURATION_MS),
            )
        }
    }

    /**
     * Fills in words for every synced line that does not already carry provider
     * word timing. Existing word timings are always preserved.
     */
    fun synthesize(
        lyrics: Lyrics,
        onsetsForLine: (lineIndex: Int, startMs: Int, endMs: Int) -> List<Long>,
        overwriteExisting: Boolean = false,
    ): Lyrics {
        val lines = lyrics.synced ?: return lyrics
        val updated = lines.mapIndexed { index, line ->
            if (!overwriteExisting && !line.words.isNullOrEmpty()) return@mapIndexed line
            val start = line.time
            val end = lines.getOrNull(index + 1)?.time ?: (start + DEFAULT_LAST_LINE_MS)
            val words = synthesizeLine(start, end, line.line, onsetsForLine(index, start, end))
            if (words.isEmpty()) line else line.copy(words = words)
        }
        return lyrics.copy(synced = updated)
    }

    /** English syllable estimate: count vowel groups, then discount a silent final e. */
    fun estimateSyllables(word: String): Int {
        val clean = word.lowercase().replace(Regex("[^a-z']"), "")
        if (clean.isEmpty()) return 1
        if (clean.length <= 3) {
            return if (clean.any { it.isVowel() }) 1 else 1
        }
        var count = 0
        var previousWasVowel = false
        for (char in clean) {
            val vowel = char.isVowel()
            if (vowel && !previousWasVowel) count++
            previousWasVowel = vowel
        }
        if (clean.endsWith("e") && !clean.endsWith("le") && count > 1) count--
        if (clean.endsWith("es") && clean.length > 4 && count > 1) {
            val before = clean[clean.length - 3]
            if (before !in "sxzch") count--
        }
        return count.coerceAtLeast(1)
    }

    private fun nearestOnset(onsets: List<Long>, target: Int): Int {
        var best = onsets.first()
        var bestDistance = kotlin.math.abs(best - target)
        for (onset in onsets) {
            val distance = kotlin.math.abs(onset - target)
            if (distance < bestDistance) {
                best = onset
                bestDistance = distance
            }
        }
        return best.toInt()
    }

    private fun Char.isVowel(): Boolean = this in "aeiouy"
}
