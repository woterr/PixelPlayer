package com.theveloper.pixelplay.data.ai.provider

/**
 * Normalizes API keys pasted from browsers, chat apps and password managers.
 *
 * Keys are frequently copied with a trailing newline, a "GEMINI_API_KEY="
 * prefix, a full request URL, surrounding quotes, a `Bearer ` prefix or
 * zero-width characters. Any of those makes the key fail authentication even
 * though the key itself is valid, so every read and write goes through here.
 */
object ApiKeySanitizer {

    private val ASSIGNMENT = Regex(
        """(?:^|[\s?&])(?:key|api[ _-]?key|gemini[ _-]?api[ _-]?key)\s*[:=]\s*([^&\s]+)""",
        RegexOption.IGNORE_CASE,
    )
    private val BEARER = Regex("""^\s*bearer\s+""", RegexOption.IGNORE_CASE)
    private val ZERO_WIDTH = setOf('\u200B', '\u200C', '\u200D', '\u2060', '\uFEFF')
    private val QUOTES = charArrayOf('"', '\'', '`')

    fun sanitize(raw: String?): String {
        val source = raw?.takeIf { it.isNotBlank() } ?: return ""

        var value = source

        // "GEMINI_API_KEY=AIza…", "?key=AIza…", "api_key: AIza…" and similar
        // pasted wrappers. Only unwrap when the marker is actually present.
        ASSIGNMENT.find(value)?.let { match ->
            value = match.groupValues[1]
        }

        value = value.trim(*QUOTES).trim().replace(BEARER, "")

        val cleaned = StringBuilder(value.length)
        for (char in value) {
            when {
                char in ZERO_WIDTH -> Unit
                char == '\u00A0' || char == '\u202F' -> Unit
                char.isWhitespace() -> Unit
                else -> cleaned.append(char)
            }
        }

        return cleaned.toString()
            .trim(*QUOTES)
            .trim()
    }

    /** Short, non-secret description for diagnostics and error messages. */
    fun fingerprint(raw: String?): String {
        val key = sanitize(raw)
        return when {
            key.isEmpty() -> "no key"
            key.length <= 8 -> "… (${key.length} chars)"
            else -> "${key.take(4)}…${key.takeLast(4)} (${key.length} chars)"
        }
    }
}
