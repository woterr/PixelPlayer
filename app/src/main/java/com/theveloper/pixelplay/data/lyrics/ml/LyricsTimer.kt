package com.theveloper.pixelplay.data.lyrics.ml

import com.theveloper.pixelplay.data.model.Lyrics
import com.theveloper.pixelplay.data.model.SyncedLine
import com.theveloper.pixelplay.data.model.SyncedWord
import java.text.Normalizer

/** Characters the acoustic model can tell apart, read from its `tokens.txt`. */
class CtcVocabulary(private val ids: Map<String, Int>) {
    val blankId = 0
    val spaceId: Int = requireNotNull(ids[" "]) { "Vocabulary without a space" }

    /** Null for punctuation and for anything the model never learned. */
    fun idOf(char: Char): Int? {
        if (!char.isLetterOrDigit() && !char.isMark() && char != '\'' && char != '’') return null
        val lower = if (char == '’') "'" else char.lowercase()
        return ids[lower] ?: ids[char.toString()]
            // "ệ" to "e" when only the plain letter is known.
            ?: ids[Normalizer.normalize(lower, Normalizer.Form.NFD).take(1)]
    }

    private fun Char.isMark() = category == CharCategory.NON_SPACING_MARK ||
        category == CharCategory.COMBINING_SPACING_MARK

    companion object {
        /** One `token id` per line. The space is written as itself, so the line starts with two spaces. */
        fun parse(lines: Sequence<String>): CtcVocabulary = CtcVocabulary(
            lines.filter { it.isNotBlank() }.associate { line ->
                line.substringBeforeLast(' ').ifEmpty { " " } to line.substringAfterLast(' ').trim().toInt()
            }
        )
    }
}

/** Lyrics prepared for [CtcAligner], and the way back from its frames to timed letters. */
class LyricsTimer(lyrics: Lyrics, private val vocabulary: CtcVocabulary) {
    private class Word(val text: String, val tokenOf: IntArray)
    private class Line(val source: SyncedLine, val hasTime: Boolean, val words: List<Word>)

    private val lines: List<Line>
    val tokens: List<CtcToken>

    init {
        val collected = mutableListOf<CtcToken>()
        var singable = 0
        val synced = lyrics.synced?.takeIf { it.isNotEmpty() }
        val sources = synced ?: lyrics.plain.orEmpty().map { it.toPlainLine() }
        lines = sources.mapNotNull { source ->
            val text = source.line.substringBefore('\n').trim()
            val words = if (SECTION_TITLE.matches(text)) emptyList() else text.split(WHITESPACE).filter { it.isNotEmpty() }
            val before = collected.size
            val timed = words.map { word ->
                Word(word, IntArray(word.length) { i ->
                    val id = vocabulary.idOf(word[i])
                    if (id == null) -1 else collected.size.also { collected += CtcToken(id, singable) }
                })
            }
            when {
                collected.size > before -> { singable++; Line(source, synced != null, timed) }
                // A "♪" keeps the time it came with; an untimed "[Chorus]" has no place in synced lyrics.
                synced != null -> Line(source, true, emptyList())
                else -> null
            }
        }
        tokens = collected
    }

    /** Characters whose probabilities the aligner will look up. */
    val columns: IntArray get() = tokens.map { it.id }.distinct().toIntArray()

    /** Start frame per singable line, or null for lyrics without times. */
    fun lineStarts(): IntArray? {
        val singable = lines.filter { it.words.isNotEmpty() }
        if (singable.isEmpty() || singable.any { !it.hasTime }) return null
        return IntArray(singable.size) { singable[it].source.time / FRAME_MS }
    }

    /** Median score of each singable line, to spot lines that are not in the song. */
    fun lineConfidence(alignment: CtcAlignment): List<Float> = tokens.indices.groupBy { tokens[it].line }
        .map { (_, of) -> of.map { alignment.score[it] }.sorted()[of.size / 2] }

    /** @param keep whether to include a singable line, by its number. */
    fun apply(alignment: CtcAlignment, keep: (Int) -> Boolean = { true }): List<SyncedLine> {
        val words = lines.flatMap { it.words }
        val startOf = words.map { word -> word.tokenOf.firstOrNull { it >= 0 }?.let { alignment.start[it] * FRAME_MS } }
        var index = 0
        var singable = 0
        val timed = lines.mapNotNull { line ->
            if (line.words.isEmpty()) return@mapNotNull line.source.copy(words = null)
            val first = index
            index += line.words.size
            if (!keep(singable++)) return@mapNotNull null
            val result = mutableListOf<SyncedWord>()
            // Words without a single known character ("—", "&") borrow the time of the next one.
            for (at in first until index) {
                val word = words[at]
                val start = (at until index).firstNotNullOfOrNull { startOf[it] }
                    ?: result.lastOrNull()?.let { it.time + it.durationMs } ?: continue
                val nextStart = (at + 1 until words.size).firstNotNullOfOrNull { startOf[it] } ?: Int.MAX_VALUE
                result += word.timed(start, nextStart, alignment)
            }
            line.source.copy(time = result.first().time, words = result)
        }
        // A kept "♪" may have been overtaken by the lines around it.
        return timed.sortedBy { it.time }
    }

    private fun Word.timed(start: Int, nextStart: Int, alignment: CtcAlignment): SyncedWord {
        val lastToken = tokenOf.lastOrNull { it >= 0 }
        val heardUntil = lastToken?.let { alignment.end[it] * FRAME_MS } ?: start
        // The model marks where a character begins, not how long it is held.
        val end = minOf(heardUntil + HELD_MS, nextStart).coerceAtLeast(start + FRAME_MS)
        val letters = IntArray(text.length)
        var previous = 0
        for (i in text.indices) {
            val token = tokenOf[i]
            // Punctuation appears together with the letter after it, or at the very end.
            val at = when {
                token >= 0 -> alignment.start[token] * FRAME_MS - start
                else -> (i until text.length).firstOrNull { tokenOf[it] >= 0 }
                    ?.let { alignment.start[tokenOf[it]] * FRAME_MS - start } ?: (end - start)
            }
            previous = at.coerceIn(previous, end - start)
            letters[i] = previous
        }
        return SyncedWord(time = start, word = text, durationMs = end - start, letters = letters.toList())
    }

    private fun String.toPlainLine() = SyncedLine(
        time = 0,
        line = substringBefore('\n'),
        romanization = substringAfter('\n', "").takeIf { it.isNotBlank() },
    )

    companion object {
        const val FRAME_MS = 20
        private const val HELD_MS = 240
        private val WHITESPACE = Regex("\\s+")
        private val SECTION_TITLE = Regex("""\[[^\]]*]""")
    }
}
