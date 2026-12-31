package com.theveloper.pixelplay.data.lyrics.alignment

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Lightweight onset detector used to place words inside an already line-timed
 * lyric. It works on an RMS envelope (cheap, no model) and is intentionally
 * conservative: missing an onset only costs accuracy, while a spurious one
 * makes words jump backwards.
 */
object OnsetDetector {

    data class Config(
        val hopMs: Int = 10,
        val windowMs: Int = 30,
        val minGapMs: Long = 90L,
        val thresholdMultiplier: Float = 1.4f,
        val neighbourFrames: Int = 8,
        val minimumFlux: Float = 0.01f,
    )

    fun detectOnsets(
        samples: FloatArray,
        sampleRate: Int,
        config: Config = Config(),
    ): List<Long> {
        if (samples.isEmpty() || sampleRate <= 0) return emptyList()
        val window = max(1, sampleRate * config.windowMs / 1000)
        val hop = max(1, sampleRate * config.hopMs / 1000)
        if (samples.size < window) return emptyList()

        val frameCount = ((samples.size - window) / hop) + 1
        val rms = FloatArray(frameCount)
        var peak = 0f
        for (frame in 0 until frameCount) {
            val start = frame * hop
            var sum = 0f
            for (i in start until start + window) {
                val sample = samples[i]
                sum += sample * sample
            }
            val value = sqrt(sum / window)
            rms[frame] = value
            if (value > peak) peak = value
        }
        if (peak <= 0f) return emptyList()
        for (i in rms.indices) rms[i] /= peak

        val flux = FloatArray(frameCount)
        for (i in 1 until frameCount) {
            flux[i] = max(0f, rms[i] - rms[i - 1])
        }

        val onsets = mutableListOf<Long>()
        var lastOnsetMs = Long.MIN_VALUE
        for (i in 1 until frameCount - 1) {
            val value = flux[i]
            if (value < config.minimumFlux) continue
            val from = max(0, i - config.neighbourFrames)
            val to = (i + config.neighbourFrames).coerceAtMost(frameCount - 1)
            var sum = 0f
            var sumSquares = 0f
            var count = 0
            for (j in from..to) {
                sum += flux[j]
                sumSquares += flux[j] * flux[j]
                count++
            }
            val mean = sum / count
            val variance = (sumSquares / count) - (mean * mean)
            val threshold = mean + config.thresholdMultiplier * sqrt(variance.coerceAtLeast(0f))
            if (value < threshold) continue

            var isPeak = true
            for (j in i - 2..i + 2) {
                if (j != i && j in flux.indices && flux[j] > value) {
                    isPeak = false
                    break
                }
            }
            if (!isPeak) continue

            val timeMs = i.toLong() * config.hopMs
            if (lastOnsetMs != Long.MIN_VALUE && abs(timeMs - lastOnsetMs) < config.minGapMs) continue
            onsets += timeMs
            lastOnsetMs = timeMs
        }
        return onsets
    }
}
