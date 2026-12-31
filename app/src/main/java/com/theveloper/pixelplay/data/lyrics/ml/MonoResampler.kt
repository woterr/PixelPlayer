package com.theveloper.pixelplay.data.lyrics.ml

import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Turns a stream of mono samples into 16 kHz while it is being decoded, so that a song is
 * never held in memory at its full rate. Filters out what 16 kHz cannot carry first:
 * otherwise cymbals would fold down into the voice.
 */
internal class MonoResampler(inputRate: Int, expectedSamples: Int) {
    private val step = inputRate.toDouble() / SAMPLE_RATE
    private val cutoff = min(1.0, SAMPLE_RATE.toDouble() / inputRate) * 0.95
    private val reach = ceil(ZERO_CROSSINGS / cutoff).toInt()
    private val width = 2 * reach
    private val kernel = Array(PHASES + 1) { phase ->
        val offset = phase.toDouble() / PHASES
        val taps = DoubleArray(width) { tap -> weight(tap - reach + 1 - offset) }
        val sum = taps.sum()
        FloatArray(width) { (taps[it] / sum).toFloat() }
    }

    /** The latest inputs, twice in a row so that any stretch of them is contiguous. */
    private val recent = FloatArray(width * 2)
    private var received = 0L
    private var output = FloatArray(expectedSamples.coerceAtLeast(SAMPLE_RATE))

    var size = 0
        private set

    fun add(sample: Float) {
        val slot = (received % width).toInt()
        recent[slot] = sample
        recent[slot + width] = sample
        received++
        while (true) {
            val position = size * step
            val base = position.toLong()
            // Needs inputs up to base + reach.
            if (base + reach >= received) return
            val taps = kernel[((position - base) * PHASES + 0.5).toInt()]
            val start = (received % width).toInt()
            var sum = 0f
            for (i in 0 until width) sum += taps[i] * recent[start + i]
            if (size == output.size) output = output.copyOf(size + size / 2)
            output[size++] = sum
        }
    }

    fun finish(): FloatArray {
        repeat(reach) { add(0f) }
        return output.copyOf(size)
    }

    private fun weight(x: Double): Double {
        if (x <= -reach || x >= reach) return 0.0
        val sinc = if (x == 0.0) 1.0 else sin(PI * x * cutoff) / (PI * x * cutoff)
        return sinc * (0.5 + 0.5 * cos(PI * x / reach))
    }

    private companion object {
        const val ZERO_CROSSINGS = 12
        const val PHASES = 256
    }
}
