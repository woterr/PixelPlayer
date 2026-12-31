package com.theveloper.pixelplay.data.lyrics.alignment

import kotlin.math.PI
import kotlin.math.sin
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class OnsetDetectorTest {

    @Test
    fun `finds synthetic vocal bursts`() {
        val sampleRate = 16_000
        val samples = FloatArray(sampleRate * 3)
        addBurst(samples, sampleRate, atMs = 1_000, durationMs = 120, amplitude = 0.8f)
        addBurst(samples, sampleRate, atMs = 2_000, durationMs = 120, amplitude = 0.8f)

        val onsets = OnsetDetector.detectOnsets(samples, sampleRate)

        assertTrue(onsets.any { it in 900L..1_150L }) { "onsets=$onsets" }
        assertTrue(onsets.any { it in 1_900L..2_150L }) { "onsets=$onsets" }
    }

    @Test
    fun `returns nothing for silence`() {
        val onsets = OnsetDetector.detectOnsets(FloatArray(16_000), 16_000)
        assertTrue(onsets.isEmpty())
    }

    private fun addBurst(
        samples: FloatArray,
        sampleRate: Int,
        atMs: Int,
        durationMs: Int,
        amplitude: Float,
    ) {
        val start = atMs * sampleRate / 1_000
        val length = durationMs * sampleRate / 1_000
        val frequency = 440.0
        for (i in 0 until length) {
            val index = start + i
            if (index >= samples.size) break
            val envelope = sin(PI * i / length)
            samples[index] += (amplitude * envelope * sin(2.0 * PI * frequency * i / sampleRate)).toFloat()
        }
    }
}
