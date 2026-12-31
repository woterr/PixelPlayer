package com.theveloper.pixelplay.data.lyrics.ml

import com.google.common.truth.Truth.assertThat
import java.nio.ByteBuffer
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class ModelIndexTest {
    private fun number(value: Int): ByteArray =
        if (value < 128) byteArrayOf(value.toByte()) else byteArrayOf((value and 127 or 128).toByte()) + number(value ushr 7)

    private fun field(id: Int, contents: ByteArray) = number(id shl 3 or 2) + number(contents.size) + contents
    private fun entry(key: String, value: String) = field(13, field(1, key.toByteArray()) + field(2, value.toByteArray()))
    private fun index(model: ByteArray) = ModelIndex.withoutWeights(ByteBuffer.wrap(model), "m.onnx")
    private fun pointer(offset: Int, length: Int) =
        entry("location", "m.onnx") + entry("offset", "$offset") + entry("length", "$length") + number(14 shl 3) + number(1)

    private val weight = ByteArray(5000) { (it % 7 + 100).toByte() }
    private val header = number(1 shl 3) + number(8)
    private val name = field(8, "w".toByteArray())

    private fun offsetOfWeight(model: ByteArray) =
        (0..model.size - weight.size).first { at -> weight.indices.all { model[at + it] == weight[it] } }

    @Test
    fun `a weight becomes a pointer into the original file`() {
        val model = header + field(7, field(5, name + field(9, weight)) + field(2, "g".toByteArray()))
        val expected = header + field(7, field(5, name + pointer(offsetOfWeight(model), 5000)) + field(2, "g".toByteArray()))
        assertThat(index(model)).isEqualTo(expected)
    }

    @Test
    fun `weights inside a branch are found`() {
        fun wrap(tensor: ByteArray) = header + field(7, field(1, field(4, "If".toByteArray()) + field(5, field(6, field(5, tensor)))))
        val model = wrap(name + field(9, weight))
        assertThat(index(model)).isEqualTo(wrap(name + pointer(offsetOfWeight(model), 5000)))
    }

    @Test
    fun `small values stay where they are`() {
        val model = header + field(7, field(5, name + field(9, ByteArray(100) { 1 })))
        assertThat(index(model)).isEqualTo(model)
    }

    @Test
    fun `a cut off file is refused`() {
        val model = header + field(7, field(5, name + field(9, weight)))
        assertThrows<IllegalArgumentException> { index(model.copyOf(model.size - 10)) }
    }
}
