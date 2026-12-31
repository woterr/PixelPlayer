package com.theveloper.pixelplay.data.lyrics.alignment

import kotlin.math.min

/** Small, dependency-free PCM helpers used by the alignment pipeline. */
object PcmUtils {

    fun downmixToMono(interleaved: FloatArray, channels: Int): FloatArray {
        if (channels <= 1) return interleaved
        val frames = interleaved.size / channels
        val mono = FloatArray(frames)
        for (frame in 0 until frames) {
            var sum = 0f
            val base = frame * channels
            for (channel in 0 until channels) {
                sum += interleaved[base + channel]
            }
            mono[frame] = sum / channels
        }
        return mono
    }

    fun centerChannel(left: FloatArray, right: FloatArray): FloatArray {
        val size = min(left.size, right.size)
        return FloatArray(size) { index -> (left[index] + right[index]) * 0.5f }
    }

    fun resampleLinear(input: FloatArray, inputRate: Int, outputRate: Int): FloatArray {
        if (input.isEmpty() || inputRate <= 0 || outputRate <= 0) return input
        if (inputRate == outputRate) return input
        val outputSize = (input.size.toLong() * outputRate / inputRate).toInt().coerceAtLeast(1)
        val result = FloatArray(outputSize)
        val step = inputRate.toDouble() / outputRate.toDouble()
        for (i in 0 until outputSize) {
            val position = i * step
            val index = position.toInt()
            val fraction = (position - index).toFloat()
            val a = input[index.coerceIn(0, input.lastIndex)]
            val b = input[(index + 1).coerceIn(0, input.lastIndex)]
            result[i] = a + (b - a) * fraction
        }
        return result
    }
}
