package com.theveloper.pixelplay.data.lyrics.ml

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/**
 * Lets a model run straight from storage. An .onnx file has its weights inside, and ONNX
 * Runtime copies those into memory; weights kept in another file it only maps, so that
 * Android can drop and reread them at will. This writes a copy of the model without its
 * weights, which says where in the original file to find them.
 *
 * ONNX files are protocol buffers: a message is a row of fields, each a number and a value.
 */
internal object ModelIndex {
    private const val MODEL_GRAPH = 7
    private const val GRAPH_NODE = 1
    private const val GRAPH_INITIALIZER = 5
    private const val NODE_ATTRIBUTE = 5
    private const val ATTRIBUTE_GRAPH = 6
    private const val TENSOR_RAW_DATA = 9
    private const val TENSOR_EXTERNAL_DATA = 13
    private const val TENSOR_DATA_LOCATION = 14
    private const val EXTERNAL = 1

    /** Small ones are often read while the model is prepared, and not worth a mapping. */
    private const val SMALLEST_WEIGHT = 4096

    /** Quick enough to do before each use, so an index never belongs to another model. */
    fun write(model: File): File {
        val index = File(model.path + ".index")
        val part = File(model.path + ".index.part")
        val bytes = RandomAccessFile(model, "r").use { it.channel.map(FileChannel.MapMode.READ_ONLY, 0, it.length()) }
        part.writeBytes(withoutWeights(bytes, model.name))
        if (!part.renameTo(index)) throw java.io.IOException("Could not write $index")
        return index
    }

    fun withoutWeights(model: ByteBuffer, name: String): ByteArray = Rewriter(model, name).model()

    private class Rewriter(private val source: ByteBuffer, private val name: String) {
        private var at = 0

        fun model() = message(0, source.limit()) { field, from, to ->
            if (field == MODEL_GRAPH) graph(from, to) else null
        }

        private fun graph(from: Int, to: Int): ByteArray = message(from, to) { field, start, end ->
            when (field) {
                GRAPH_INITIALIZER -> tensor(start, end)
                // Branches and loops have graphs of their own, with weights.
                GRAPH_NODE -> message(start, end) { inNode, a, b ->
                    if (inNode != NODE_ATTRIBUTE) null else message(a, b) { inAttribute, c, d ->
                        if (inAttribute == ATTRIBUTE_GRAPH) graph(c, d) else null
                    }
                }
                else -> null
            }
        }

        private fun tensor(from: Int, to: Int): ByteArray? {
            var offset = 0
            var length = 0
            val rest = message(from, to) { field, start, end ->
                if (field == TENSOR_RAW_DATA) {
                    offset = start
                    length = end - start
                    ByteArray(0).takeIf { length >= SMALLEST_WEIGHT }
                } else {
                    null
                }
            }
            if (length < SMALLEST_WEIGHT) return null
            val out = ByteArrayOutputStream()
            out.write(rest)
            for ((key, value) in listOf("location" to name, "offset" to "$offset", "length" to "$length")) {
                val entry = ByteArrayOutputStream()
                entry.field(1, key.encodeToByteArray())
                entry.field(2, value.encodeToByteArray())
                out.field(TENSOR_EXTERNAL_DATA, entry.toByteArray())
            }
            out.number(TENSOR_DATA_LOCATION shl 3)
            out.number(EXTERNAL)
            return out.toByteArray()
        }

        /** Copies a message; [replace] gives a field's new contents, empty to drop it, null to keep it. */
        private fun message(from: Int, to: Int, replace: (field: Int, from: Int, to: Int) -> ByteArray?): ByteArray {
            val out = ByteArrayOutputStream()
            var position = from
            while (position < to) {
                val start = position
                at = start
                val key = number()
                val field = (key ushr 3).toInt()
                val end: Int
                var replacement: ByteArray? = null
                when ((key and 7).toInt()) {
                    0 -> { number(); end = at }
                    1 -> end = at + 8
                    2 -> {
                        val size = number()
                        val contents = at
                        require(size in 0..(to - contents).toLong()) { "Not a model" }
                        end = contents + size.toInt()
                        replacement = replace(field, contents, end)
                    }
                    5 -> end = at + 4
                    else -> throw IllegalArgumentException("Not a model")
                }
                require(end <= to) { "Not a model" }
                if (replacement == null) out.copy(start, end) else if (replacement.isNotEmpty()) out.field(field, replacement)
                position = end
            }
            return out.toByteArray()
        }

        private fun number(): Long {
            var value = 0L
            var shift = 0
            while (true) {
                val byte = source.get(at++).toInt()
                value = value or ((byte and 0x7F).toLong() shl shift)
                if (byte >= 0) return value
                shift += 7
            }
        }

        private fun ByteArrayOutputStream.copy(from: Int, to: Int) {
            val bytes = ByteArray(to - from)
            source.duplicate().apply { position(from) }.get(bytes)
            write(bytes)
        }

        private fun ByteArrayOutputStream.field(field: Int, contents: ByteArray) {
            number((field shl 3) or 2)
            number(contents.size)
            write(contents)
        }

        private fun ByteArrayOutputStream.number(value: Int) {
            var rest = value
            while (rest > 0x7F) {
                write((rest and 0x7F) or 0x80)
                rest = rest ushr 7
            }
            write(rest)
        }
    }
}
