package com.theveloper.pixelplay.data.lyrics.ml

import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.LongBuffer
import kotlin.math.exp
import kotlin.math.ln
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** A line Whisper wrote, with roughly when it is sung. */
data class TranscribedLine(val startMs: Int, val endMs: Int, val text: String)

/** Writes down what is sung, for songs without lyrics. Whisper by OpenAI, in ONNX form. */
class WhisperTranscriber(
    encoder: File,
    decoder: File,
    vocabulary: File,
    config: File,
    threads: Int,
) : AutoCloseable {
    private val environment = OrtEnvironment.getEnvironment()
    private val encoderSession = environment.openModel(encoder, threads)
    private val decoderSession = try {
        environment.openModel(decoder, threads)
    } catch (e: Throwable) {
        encoderSession.close()
        throw e
    }
    private val pieces: Array<String?>
    private val suppressed: IntArray
    private val suppressedAtStart: IntArray
    private val languages: IntRange
    private val startToken: Int
    private val transcribe: Int
    private val noSpeech: Int
    private val firstTimestamp: Int
    private val pastNames = decoderSession.inputNames.filter { it.startsWith("past_key_values") }
    private val heads: Long
    private val headSize: Long
    private val mel: WhisperMel

    init {
        val settings = Json.parseToJsonElement(config.readText()).jsonObject
        fun number(key: String) = settings.getValue(key).jsonPrimitive.int
        fun numbers(key: String) = settings.getValue(key).jsonArray.map { it.jsonPrimitive.int }.toIntArray()
        firstTimestamp = number("no_timestamps_token_id") + 1
        startToken = number("decoder_start_token_id")
        // The layout is fixed: start, languages, translate, transcribe, ..., no speech, no timestamps.
        transcribe = firstTimestamp - 5
        noSpeech = firstTimestamp - 2
        languages = startToken + 1..transcribe - 2
        suppressed = numbers("suppress_tokens") + (firstTimestamp - 1)
        suppressedAtStart = numbers("begin_suppress_tokens")
        val words = Json.parseToJsonElement(vocabulary.readText()).jsonObject
        pieces = arrayOfNulls(END)
        words.forEach { (piece, id) -> id.jsonPrimitive.int.let { if (it < END) pieces[it] = piece } }
        val shape = (decoderSession.inputInfo.getValue(pastNames.first()).info as ai.onnxruntime.TensorInfo).shape
        heads = shape[1]
        headSize = shape[3]
        val bands = (encoderSession.inputInfo.values.first().info as ai.onnxruntime.TensorInfo).shape[1]
        mel = WhisperMel(bands.toInt().takeIf { it > 0 } ?: 80)
    }

    /** @param onProgress called with 0..1; throw from it to stop. */
    fun transcribe(audio: FloatArray, onProgress: (Float) -> Unit): List<TranscribedLine> {
        val language = detectLanguage(audio)
        val lines = mutableListOf<TranscribedLine>()
        var at = 0
        while (at < audio.size - SAMPLE_RATE / 2) {
            onProgress(at.toFloat() / audio.size)
            encode(audio, at).use { heard ->
                val tokens = decode(heard, intArrayOf(startToken, language, transcribe), onProgress = { onProgress(at.toFloat() / audio.size) })
                at += readLines(tokens, at, audio.size, lines)
            }
        }
        onProgress(1f)
        return lines
    }

    /** Intros are often instrumental, so the vote is taken at three places in the song. */
    private fun detectLanguage(audio: FloatArray): Int {
        val votes = FloatArray(languages.last - languages.first + 1)
        val latest = (audio.size - WhisperMel.CLIP).coerceAtLeast(0)
        val places = listOf(0.2f, 0.45f, 0.7f).map { (audio.size * it).toInt().coerceAtMost(latest) }.distinct()
        for (place in places) {
            encode(audio, place).use { heard ->
                Decoder(heard).use { decoder ->
                    val logits = decoder.next(intArrayOf(startToken))
                    val inRange = FloatArray(votes.size) { logits[languages.first + it] }
                    val highest = inRange.max()
                    val total = inRange.sumOf { exp((it - highest).toDouble()) }
                    inRange.forEachIndexed { i, value -> votes[i] += (exp((value - highest).toDouble()) / total).toFloat() }
                }
            }
        }
        return languages.first + votes.indices.maxBy { votes[it] }
    }

    private fun encode(audio: FloatArray, from: Int): OnnxTensor {
        val features = mel.compute(audio, from)
        val shape = longArrayOf(1, (features.size / WhisperMel.FRAMES).toLong(), WhisperMel.FRAMES.toLong())
        return OnnxTensor.createTensor(environment, FloatBuffer.wrap(features), shape).use { input ->
            encoderSession.run(mapOf(encoderSession.inputNames.first() to input)).use { it.detach(0) }
        }
    }

    /** Copies an output, so that it outlives the result it came with. */
    private fun OrtSession.Result.detach(index: Int): OnnxTensor {
        val output = this[index] as OnnxTensor
        val source = output.floatBuffer
        val copy = ByteBuffer.allocateDirect(source.remaining() * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        copy.put(source).rewind()
        return OnnxTensor.createTensor(environment, copy, output.info.shape)
    }

    /** Greedy decoding under Whisper's timestamp rules. Empty when nobody seems to sing. */
    private fun decode(heard: OnnxTensor, prompt: IntArray, onProgress: () -> Unit): List<Int> = Decoder(heard).use { decoder ->
        val tokens = mutableListOf<Int>()
        var logits = decoder.next(prompt)
        val silence = probability(logits, noSpeech)
        var certainty = 0.0
        while (tokens.size < MAX_TOKENS) {
            onProgress()
            restrict(logits, tokens)
            val token = logits.indices.maxBy { logits[it] }
            certainty += ln(probability(logits, token).toDouble() + 1e-10)
            if (token == END) break
            tokens += token
            if (isLooping(tokens)) {
                // Stuck on a phrase. Keep it once and go on with the next stretch of the song.
                while (isLooping(tokens)) tokens.removeAt(tokens.lastIndex)
                break
            }
            logits = decoder.next(intArrayOf(token))
        }
        if (silence > 0.6f && certainty / (tokens.size + 1) < -1.0) emptyList() else tokens
    }

    private fun probability(logits: FloatArray, token: Int): Float {
        val highest = logits.max()
        var total = 0.0
        for (value in logits) total += exp((value - highest).toDouble())
        return (exp((logits[token] - highest).toDouble()) / total).toFloat()
    }

    private fun restrict(logits: FloatArray, tokens: List<Int>) {
        fun forbid(range: IntRange) { for (i in range) logits[i] = Float.NEGATIVE_INFINITY }
        for (token in suppressed) logits[token] = Float.NEGATIVE_INFINITY
        forbid(END + 1 until firstTimestamp)
        if (tokens.isEmpty()) {
            for (token in suppressedAtStart) logits[token] = Float.NEGATIVE_INFINITY
            // A line begins with its time, within the first second of what is left.
            forbid(0 until firstTimestamp)
            forbid(firstTimestamp + 51..logits.lastIndex)
            return
        }
        val lastIsTime = tokens.last() >= firstTimestamp
        val previousIsTime = tokens.size < 2 || tokens[tokens.size - 2] >= firstTimestamp
        // Times come in pairs, an end and the next start, and never go back.
        if (lastIsTime) {
            if (previousIsTime) forbid(firstTimestamp..logits.lastIndex) else forbid(0 until END)
        }
        tokens.lastOrNull { it >= firstTimestamp }?.let { latest ->
            forbid(firstTimestamp until if (lastIsTime && !previousIsTime) latest else latest + 1)
        }
        // When some time or other is likelier than any single word, it is time for a time.
        val highestWord = (0 until firstTimestamp).maxOf { logits[it] }
        val highestTime = (firstTimestamp..logits.lastIndex).maxOf { logits[it] }
        if (highestTime == Float.NEGATIVE_INFINITY) return
        val times = highestTime + ln((firstTimestamp..logits.lastIndex).sumOf { exp((logits[it] - highestTime).toDouble()) })
        if (times > highestWord) forbid(0 until firstTimestamp)
    }

    /** The same 2 to 40 tokens four times in a row, not counting times. */
    private fun isLooping(tokens: List<Int>): Boolean {
        val words = tokens.filter { it < END }
        if (tokens.isEmpty() || tokens.last() >= firstTimestamp) return false
        return (2..minOf(40, words.size / 4)).any { length ->
            (1..length * 3).all { words[words.size - it] == words[words.size - it - length] }
        }
    }

    /** Appends the lines in [tokens]; returns how many samples they covered. */
    private fun readLines(tokens: List<Int>, at: Int, total: Int, lines: MutableList<TranscribedLine>): Int {
        val offset = (at * 1000L / SAMPLE_RATE).toInt()
        val songEnd = (total * 1000L / SAMPLE_RATE).toInt()
        fun time(token: Int) = (token - firstTimestamp) * 20
        var start: Int? = null
        var lastEnd = 0
        val words = mutableListOf<Int>()
        for (token in tokens) {
            if (token < firstTimestamp) {
                words += token
                continue
            }
            if (words.isEmpty()) {
                start = time(token)
                continue
            }
            lastEnd = time(token)
            lines.addLine(offset + (start ?: 0), offset + lastEnd, words)
            words.clear()
            start = null
        }
        if (words.isNotEmpty()) {
            // Unfinished. Listen again from its start, unless it already is the whole window.
            val from = start ?: 0
            if (from >= 1_000 && lastEnd > 0) return from * (SAMPLE_RATE / 1000)
            lines.addLine(offset + from, minOf(offset + 30_000, songEnd), words)
            return WhisperMel.CLIP
        }
        return if (lastEnd >= 1_000) lastEnd * (SAMPLE_RATE / 1000) else WhisperMel.CLIP
    }

    private fun MutableList<TranscribedLine>.addLine(start: Int, end: Int, tokens: List<Int>) {
        val text = text(tokens).trim()
        // "(Music)", "♪" and the like describe the sound instead of writing it down.
        if (text.none { it.isLetterOrDigit() } || DESCRIPTION.matches(text)) return
        add(TranscribedLine(start, end, text))
    }

    /** Pieces are bytes in disguise; a character may be spread over several. */
    private fun text(tokens: List<Int>): String {
        val bytes = ByteArrayOutputStream()
        for (token in tokens) pieces[token]?.forEach { char -> BYTE_OF[char]?.let(bytes::write) }
        return bytes.toString(Charsets.UTF_8.name()).replace("\uFFFD", "")
    }

    override fun close() {
        decoderSession.close()
        encoderSession.close()
    }

    /** One pass over 30 s. Keeps what the decoder already worked out, so each token is cheap. */
    private inner class Decoder(private val heard: OnnxTensor) : AutoCloseable {
        private val empty = OnnxTensor.createTensor(environment, FloatBuffer.allocate(0), longArrayOf(1, heads, 0, headSize))
        private var first: OrtSession.Result? = null
        private var latest: OrtSession.Result? = null

        fun next(tokens: IntArray): FloatArray {
            val ids = LongBuffer.wrap(LongArray(tokens.size) { tokens[it].toLong() })
            OnnxTensor.createTensor(environment, ids, longArrayOf(1, tokens.size.toLong())).use { input ->
                val flag = ByteBuffer.allocateDirect(1).put(0, if (first == null) 0 else 1)
                OnnxTensor.createTensor(environment, flag, longArrayOf(1), OnnxJavaType.BOOL).use { useCache ->
                    val inputs = HashMap<String, OnnxTensor>()
                    inputs["input_ids"] = input
                    inputs["encoder_hidden_states"] = heard
                    if ("use_cache_branch" in decoderSession.inputNames) inputs["use_cache_branch"] = useCache
                    for (name in pastNames) {
                        // What was heard does not change, so that half only comes with the first run.
                        val source = if (".encoder." in name) first else latest
                        inputs[name] = source?.get(name.replace("past_key_values", "present"))?.get() as OnnxTensor? ?: empty
                    }
                    val result = decoderSession.run(inputs)
                    if (latest !== first) latest?.close()
                    if (first == null) first = result
                    latest = result
                    val output = result[0] as OnnxTensor
                    val size = output.info.shape[2].toInt()
                    val logits = output.floatBuffer
                    logits.position(logits.limit() - size)
                    return FloatArray(size).also { logits.get(it) }
                }
            }
        }

        override fun close() {
            if (latest !== first) latest?.close()
            first?.close()
            empty.close()
        }
    }

    private companion object {
        const val END = 50257
        const val MAX_TOKENS = 220
        val DESCRIPTION = Regex("""[(\[*♪].*[)\]*♪]""")

        /** GPT-2 writes the bytes that are not printable as the characters from U+0100 on. */
        val BYTE_OF: Map<Char, Int> = buildMap {
            var next = 256
            for (byte in 0..255) {
                val printable = byte in 33..126 || byte in 161..172 || byte in 174..255
                put(if (printable) byte.toChar() else (next++).toChar(), byte)
            }
        }
    }
}
