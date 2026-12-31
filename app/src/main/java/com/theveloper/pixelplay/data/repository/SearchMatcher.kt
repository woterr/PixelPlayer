package com.theveloper.pixelplay.data.repository

import java.text.Normalizer

/**
 * Decides whether, and how well, something in the library matches a search.
 *
 * Every word of the query has to occur, in any order and in any field, so
 * "weeknd blinding" finds "Blinding Lights" by The Weeknd. Case, accents and
 * punctuation are ignored on both sides: "beyonce" finds "Beyoncé", "dont" finds "Don't".
 */
class SearchMatcher(query: String) {
    private val tokens: List<String> = normalize(query).split(' ').filter { it.isNotEmpty() }
        // A name made of symbols only ("!!!", "+") has no words; compare it as typed.
        .ifEmpty { listOfNotNull(query.trim().lowercase().takeIf { it.isNotEmpty() }) }
    private val phrase = tokens.joinToString(" ")
    private val compact = phrase.replace(" ", "")
    private val isSymbolic = normalize(query).isBlank()

    /**
     * The most selective word, for a LIKE that narrows the rows down before [rank] judges
     * them. Empty (match all) when SQLite could not compare it: LIKE folds only ASCII case.
     */
    val sqlToken: String = tokens.maxByOrNull { it.length }
        ?.takeIf { token -> !isSymbolic && token.all { it.code < 128 } }.orEmpty()

    /** Lower is better, null is no match. A match in [title] always beats one that needs [others]. */
    fun rank(title: String, vararg others: String?): Int? {
        if (tokens.isEmpty()) return null
        val name = fold(title)
        if (name == phrase) return 0
        if (name.startsWith("$phrase ")) return 1
        if (name.startsWith(phrase)) return 2
        if (tokens.all { name.hasWordStartingWith(it) }) return 3
        if (tokens.all { it in name }) return 4
        if (others.isEmpty()) return if (startsWithCompact(name)) 7 else null
        val everything = others.fold(name) { all, field -> if (field == null) all else "$all ${fold(field)}" }
        if (tokens.all { everything.hasWordStartingWith(it) }) return 5
        if (tokens.all { it in everything }) return 6
        return if (startsWithCompact(name) || others.any { it != null && startsWithCompact(fold(it)) }) 7 else null
    }

    /** "acdc" for "AC/DC", "jayz" for "Jay-Z". */
    private fun startsWithCompact(field: String) =
        compact.length >= 3 && field.replace(" ", "").startsWith(compact)

    private fun fold(value: String) = if (isSymbolic) value.trim().lowercase() else normalize(value)

    private fun String.hasWordStartingWith(token: String): Boolean {
        var at = indexOf(token)
        while (at >= 0) {
            if (at == 0 || this[at - 1] == ' ') return true
            at = indexOf(token, at + 1)
        }
        return false
    }

    companion object {
        private val LATIN_ACCENTS = Regex("[\\u0300-\\u036f]")

        /** Lower case, no Latin accents, no apostrophes, any other punctuation as one space. */
        fun normalize(value: String): String {
            val plain = if (value.all { it.code < 128 }) {
                value
            } else {
                // Recomposed afterwards, or Hangul would stay split into single letters.
                Normalizer.normalize(
                    Normalizer.normalize(value, Normalizer.Form.NFKD).replace(LATIN_ACCENTS, ""),
                    Normalizer.Form.NFC,
                )
            }
            val out = StringBuilder(plain.length)
            for (char in plain.lowercase()) {
                when {
                    char.isLetterOrDigit() || char.isCombiningMark() || char.isSurrogate() -> out.append(
                        when (char) { 'ø' -> 'o'; 'ł' -> 'l'; 'đ' -> 'd'; 'ı' -> 'i'; else -> char }
                    )
                    char == '\'' || char == '’' || char == '‘' || char == '`' -> Unit
                    out.isNotEmpty() && out.last() != ' ' -> out.append(' ')
                }
            }
            return out.trim().toString()
        }

        /** Vowel signs of Indic, Thai or Arabic text are part of the word, not punctuation. */
        private fun Char.isCombiningMark() = category == CharCategory.NON_SPACING_MARK ||
            category == CharCategory.COMBINING_SPACING_MARK
    }
}

/** The matching items, best first. Equally good ones keep the order they came in. */
internal inline fun <T> List<T>.rankedBy(rank: (T) -> Int?): List<T> =
    mapNotNull { item -> rank(item)?.let { item to it } }.sortedBy { it.second }.map { it.first }
