package com.theveloper.pixelplay.data.links

/**
 * Answers another phone the way an NFC Forum Type 4 tag does: it selects the tag application, then
 * a file that describes the tag, then the file with the message, and reads both in pieces.
 */
internal class NdefTag(message: ByteArray, private val onRead: () -> Unit = {}) {
    private val content = message.size.toTwoBytes() + message
    private val description = byteArrayOf(0x00, 0x0F, 0x20, 0x00, MAX_READ.toByte(), 0x00, 0xFF.toByte(), 0x04, 0x06) +
        CONTENT_ID + content.size.toTwoBytes() + byteArrayOf(0x00, 0xFF.toByte()) // Readable, not writable.

    private var opened = false
    private var file: ByteArray? = null

    fun answer(command: ByteArray): ByteArray {
        if (command.size < 4 || command[0] != 0.toByte()) return NOT_SUPPORTED
        return when (command[1]) {
            SELECT -> select(command)
            READ -> read(command)
            else -> NOT_SUPPORTED
        }
    }

    private fun select(command: ByteArray): ByteArray {
        val length = command.getOrNull(4)?.toUByte()?.toInt() ?: return WRONG_LENGTH
        if (command.size < 5 + length) return WRONG_LENGTH
        val id = command.copyOfRange(5, 5 + length)
        if (command[2] == BY_NAME) {
            opened = id.contentEquals(APPLICATION)
            file = null
            return if (opened) OK else NOT_FOUND
        }
        file = when {
            !opened -> null
            id.contentEquals(DESCRIPTION_ID) -> description
            id.contentEquals(CONTENT_ID) -> content
            else -> null
        }
        return if (file != null) OK else NOT_FOUND
    }

    private fun read(command: ByteArray): ByteArray {
        val from = file ?: return NOT_FOUND
        val start = (command[2].toUByte().toInt() shl 8) or command[3].toUByte().toInt()
        if (start >= from.size) return WRONG_OFFSET
        val wanted = command.getOrNull(4)?.toUByte()?.toInt()?.takeIf { it > 0 } ?: MAX_READ
        val end = minOf(start + wanted, from.size)
        if (from === content && end == content.size) onRead()
        return from.copyOfRange(start, end) + OK
    }

    private companion object {
        const val SELECT = 0xA4.toByte()
        const val READ = 0xB0.toByte()
        const val BY_NAME = 0x04.toByte()
        const val MAX_READ = 0xFF
        val APPLICATION = byteArrayOf(0xD2.toByte(), 0x76, 0x00, 0x00, 0x85.toByte(), 0x01, 0x01)
        val DESCRIPTION_ID = byteArrayOf(0xE1.toByte(), 0x03)
        val CONTENT_ID = byteArrayOf(0xE1.toByte(), 0x04)
        val OK = byteArrayOf(0x90.toByte(), 0x00)
        val NOT_FOUND = byteArrayOf(0x6A, 0x82.toByte())
        val WRONG_LENGTH = byteArrayOf(0x67, 0x00)
        val WRONG_OFFSET = byteArrayOf(0x6B, 0x00)
        val NOT_SUPPORTED = byteArrayOf(0x6D, 0x00)

        fun Int.toTwoBytes() = byteArrayOf((this shr 8).toByte(), toByte())
    }
}
