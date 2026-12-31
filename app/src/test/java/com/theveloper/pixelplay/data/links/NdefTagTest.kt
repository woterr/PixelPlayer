package com.theveloper.pixelplay.data.links

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

/** Reads the tag the way Android's own NFC stack does. */
class NdefTagTest {
    private val open = "00A4040007D276000085010100"
    private val selectDescription = "00A4000C02E103"
    private val selectContent = "00A4000C02E104"

    private fun hex(text: String) = text.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    private fun NdefTag.send(text: String) = answer(hex(text)).joinToString("") { "%02X".format(it) }

    @Test
    fun `another phone reads a long message in pieces`() {
        val message = ByteArray(600) { it.toByte() }
        var reads = 0
        val tag = NdefTag(message) { reads++ }
        assertThat(tag.send(open)).isEqualTo("9000")
        assertThat(tag.send(selectDescription)).isEqualTo("9000")
        assertThat(tag.send("00B000000F")).isEqualTo("000F2000FF00FF0406E104025A00FF9000")
        assertThat(tag.send(selectContent)).isEqualTo("9000")
        assertThat(tag.send("00B0000002")).isEqualTo("02589000")

        var received = ByteArray(0)
        while (received.size < message.size) {
            assertThat(reads).isEqualTo(0)
            val length = minOf(255, message.size - received.size)
            val part = tag.send("00B0%04X%02X".format(2 + received.size, length))
            assertThat(part).endsWith("9000")
            received += hex(part.dropLast(4))
        }
        assertThat(received).isEqualTo(message)
        assertThat(reads).isEqualTo(1)
    }

    @Test
    fun `a phone that asks for Google's exchange first can still read the link`() {
        val tag = NdefTag(byteArrayOf(1, 2, 3))
        assertThat(tag.send("00A4040006A0000004760900")).isEqualTo("6A82")
        assertThat(tag.send(open)).isEqualTo("9000")
        assertThat(tag.send(selectContent)).isEqualTo("9000")
        assertThat(tag.send("00B0000005")).isEqualTo("00030102039000")
    }

    @Test
    fun `other applications, files and commands are refused`() {
        val tag = NdefTag(byteArrayOf(1, 2, 3))
        assertThat(tag.send(selectContent)).isEqualTo("6A82")
        assertThat(tag.send("00B0000002")).isEqualTo("6A82")
        assertThat(tag.send("00A4040007A0000000041010")).isEqualTo("6A82")
        tag.send(open)
        assertThat(tag.send("00A4000C02E105")).isEqualTo("6A82")
        tag.send(selectContent)
        assertThat(tag.send("00B0010002")).isEqualTo("6B00")
        assertThat(tag.send("00D6000001FF")).isEqualTo("6D00")
        assertThat(tag.send("00A404")).isEqualTo("6D00")
        assertThat(tag.send("00A4040007D276")).isEqualTo("6700")
    }
}
