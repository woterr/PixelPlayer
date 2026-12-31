package com.theveloper.pixelplay.data.lyrics.ml

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.io.File
import java.nio.FloatBuffer
import kotlin.math.sqrt

internal const val SAMPLE_RATE = 16_000

/**
 * Opens [file] for a one-off job with as little memory as possible: the weights stay in
 * storage, and what a run used is given back instead of being pooled.
 */
internal fun OrtEnvironment.openModel(file: File, threads: Int): OrtSession =
    OrtSession.SessionOptions().use { options ->
        options.setIntraOpNumThreads(threads)
        options.setCPUArenaAllocator(false)
        options.setMemoryPatternOptimization(false)
        // Otherwise the weights are copied into memory after all, rearranged. On a Pixel 8 that
        // is 300 MB more for being 13% faster.
        options.addConfigEntry("session.disable_prepacking", "1")
        createSession(ModelIndex.write(file).absolutePath, options)
    }

/**
 * Omnilingual ASR (CTC, 300M) by Meta: takes 16 kHz audio and says, for every 20 ms, how
 * likely each of ten thousand characters is.
 */
class CtcAcousticModel(file: File, threads: Int) : AutoCloseable {
    private val environment = OrtEnvironment.getEnvironment()
    private val session = environment.openModel(file, threads)

    /** @param onProgress called with 0..1 after each chunk; throw from it to stop. */
    fun listen(audio: FloatArray, vocabulary: CtcVocabulary, columns: IntArray, onProgress: (Float) -> Unit): CtcEmissions {
        val totalFrames = audio.size / FRAME
        val collector = CtcAligner.Collector(columns, vocabulary.blankId, vocabulary.spaceId, totalFrames)
        val chunk = FloatArray(CONTEXT * 2 + CORE)
        var done = 0
        while (done < totalFrames) {
            val from = done * FRAME - CONTEXT
            for (i in chunk.indices) chunk[i] = audio.getOrElse(from + i) { 0f }
            chunk.standardize()
            val wanted = minOf(CORE / FRAME, totalFrames - done)
            OnnxTensor.createTensor(environment, FloatBuffer.wrap(chunk), longArrayOf(1, chunk.size.toLong())).use { input ->
                session.run(mapOf(session.inputNames.first() to input)).use { result ->
                    val output = result[0] as OnnxTensor
                    val logits = output.floatBuffer
                    val frames = output.info.shape[1].toInt()
                    val row = FloatArray(output.info.shape[2].toInt())
                    for (frame in 0 until wanted) {
                        // The last chunk is one frame short: there is nothing after its padding.
                        logits.position(minOf(frame + CONTEXT / FRAME, frames - 1) * row.size)
                        logits.get(row)
                        collector.add(row)
                    }
                }
            }
            done += wanted
            onProgress(done.toFloat() / totalFrames)
        }
        return collector.build()
    }

    override fun close() = session.close()

    private fun FloatArray.standardize() {
        var mean = 0.0
        for (v in this) mean += v
        mean /= size
        var variance = 0.0
        for (v in this) variance += (v - mean) * (v - mean)
        val scale = 1.0 / (sqrt(variance / size) + 1e-5)
        for (i in indices) this[i] = ((this[i] - mean) * scale).toFloat()
    }

    private companion object {
        const val FRAME = 320
        // Each 8 s is heard with 2 s around it, so that no word is cut at a seam. Memory grows
        // with the length: 184 MB on a Pixel 8, and 284 MB for 16 s.
        const val CONTEXT = 2 * SAMPLE_RATE
        const val CORE = 8 * SAMPLE_RATE
    }
}
