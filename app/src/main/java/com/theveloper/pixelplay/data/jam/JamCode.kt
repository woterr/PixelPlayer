package com.theveloper.pixelplay.data.jam

import java.security.SecureRandom

/**
 * Human-friendly Jam codes. The alphabet omits 0/O, 1/I and other glyphs that
 * are easy to confuse when someone reads a code out loud or types it from a QR.
 */
object JamCode {
    const val LENGTH = 6
    private const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    private val random = SecureRandom()

    fun generate(): String = buildString(LENGTH) {
        repeat(LENGTH) { append(ALPHABET[random.nextInt(ALPHABET.length)]) }
    }

    fun normalize(raw: String): String {
        val text = raw.trim()
        val tail = if (text.contains("code=", ignoreCase = true)) {
            text.substringAfter("code=", text)
        } else {
            text
        }
        return tail.uppercase().filter { it in ALPHABET }.take(LENGTH)
    }

    fun isValid(code: String): Boolean =
        code.length == LENGTH && code.all { it in ALPHABET }
}
