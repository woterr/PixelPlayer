package com.theveloper.pixelplay.data.youtube

import java.text.Normalizer

private val COMBINING = Regex("""\p{Mn}+""")
private val BETWEEN_ARTISTS = Regex("""\s*[,;/|·•]\s*|\s+(?:&|and|x|vs\.?|feat\.?|ft\.?|featuring|with)\s+|\s+-\s+topic$""", RegexOption.IGNORE_CASE)

/** The name without what files and YouTube spell differently: accents, marks, "&" and a leading "The". */
private fun looseKey(name: String): String = Normalizer.normalize(name, Normalizer.Form.NFD)
    .replace(COMBINING, "").lowercase().replace("&", " and ").trim().removePrefix("the ")
    .filter(Char::isLetterOrDigit)

/** The first of several artists named together, or null when [name] is just one. */
internal fun firstArtistOf(name: String): String? =
    BETWEEN_ARTISTS.split(name.trim()).firstOrNull { it.isNotBlank() }?.trim()?.takeIf { it != name.trim() }

/** The search result that is [name], or else the first artist it names. Never just a similar one. */
internal fun <T> artistNamed(name: String, found: List<T>, title: (T) -> String): T? {
    fun same(wanted: String): T? {
        val key = looseKey(wanted)
        return found.firstOrNull { title(it).equals(wanted.trim(), ignoreCase = true) }
            ?: found.firstOrNull { key.isNotEmpty() && looseKey(title(it)) == key }
    }
    return same(name) ?: firstArtistOf(name)?.let(::same)
}
