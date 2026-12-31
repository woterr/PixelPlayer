package com.theveloper.pixelplay.data.lyrics.ml

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sin

/** The log-mel spectrogram Whisper was trained on: 25 ms windows every 10 ms, for 30 s. */
internal class WhisperMel(private val bands: Int) {
    private val window = FloatArray(WINDOW) { (0.5 - 0.5 * cos(2 * PI * it / WINDOW)).toFloat() }
    private val cosine = FloatArray(WINDOW) { cos(2 * PI * it / WINDOW).toFloat() }
    private val sine = FloatArray(WINDOW) { sin(2 * PI * it / WINDOW).toFloat() }
    private val filters = melFilters()

    /** 30 s of [audio] from sample [from], silent past its end, as `bands * 3000`. */
    fun compute(audio: FloatArray, from: Int): FloatArray {
        val out = FloatArray(bands * FRAMES)
        val even = FloatArray(HALF + 1)
        val odd = FloatArray(HALF + 1)
        val power = FloatArray(BINS)
        // The clip ends after 30 s; its edges are mirrored, as the original does.
        fun sample(i: Int): Float {
            val at = if (i < 0) -i else if (i >= CLIP) 2 * CLIP - 2 - i else i
            return audio.getOrElse(from + at) { 0f }
        }
        var highest = -10f
        for (frame in 0 until FRAMES) {
            val start = frame * HOP - HALF
            // x[n] and x[N-n] share a cosine and have opposite sines: half the work.
            even[0] = sample(start) * window[0]
            even[HALF] = sample(start + HALF) * window[HALF]
            for (n in 1 until HALF) {
                val a = sample(start + n) * window[n]
                val b = sample(start + WINDOW - n) * window[WINDOW - n]
                even[n] = a + b
                odd[n] = a - b
            }
            for (bin in 0 until BINS) {
                var re = even[0] + if (bin and 1 == 0) even[HALF] else -even[HALF]
                var im = 0f
                var at = 0
                for (n in 1 until HALF) {
                    at += bin
                    if (at >= WINDOW) at -= WINDOW
                    re += even[n] * cosine[at]
                    im += odd[n] * sine[at]
                }
                power[bin] = re * re + im * im
            }
            for (band in 0 until bands) {
                val filter = filters[band]
                var sum = 0f
                for (i in filter.weights.indices) sum += filter.weights[i] * power[filter.first + i]
                val value = log10(max(sum, 1e-10f))
                if (value > highest) highest = value
                out[band * FRAMES + frame] = value
            }
        }
        for (i in out.indices) out[i] = (max(out[i], highest - 8f) + 4f) / 4f
        return out
    }

    private class Filter(val first: Int, val weights: FloatArray)

    /** Triangles on the Slaney mel scale, each with the same area. */
    private fun melFilters(): List<Filter> {
        fun toMel(hz: Double) = if (hz < 1000) hz * 3 / 200 else 15 + ln(hz / 1000) / LOG_STEP
        fun toHz(mel: Double) = if (mel < 15) mel * 200 / 3 else 1000 * exp((mel - 15) * LOG_STEP)
        val top = toMel(SAMPLE_RATE / 2.0)
        val edges = DoubleArray(bands + 2) { toHz(top * it / (bands + 1)) }
        return List(bands) { band ->
            val (low, mid, high) = Triple(edges[band], edges[band + 1], edges[band + 2])
            val weights = FloatArray(BINS) { bin ->
                val hz = bin * SAMPLE_RATE.toDouble() / WINDOW
                (max(0.0, minOf((hz - low) / (mid - low), (high - hz) / (high - mid))) * 2 / (high - low)).toFloat()
            }
            val first = weights.indexOfFirst { abs(it) > 0 }.coerceAtLeast(0)
            Filter(first, weights.copyOfRange(first, weights.indexOfLast { abs(it) > 0 }.coerceAtLeast(first) + 1))
        }
    }

    companion object {
        const val FRAMES = 3000
        const val CLIP = 30 * SAMPLE_RATE
        private const val WINDOW = 400
        private const val HALF = WINDOW / 2
        private const val BINS = HALF + 1
        private const val HOP = 160
        private val LOG_STEP = ln(6.4) / 27
    }
}
