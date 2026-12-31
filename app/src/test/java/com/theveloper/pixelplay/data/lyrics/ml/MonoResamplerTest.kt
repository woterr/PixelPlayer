package com.theveloper.pixelplay.data.lyrics.ml

import com.google.common.truth.Truth.assertThat
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt
import org.junit.jupiter.api.Test

class MonoResamplerTest {
    private fun resample(rate: Int, hz: Double) = MonoResampler(rate, 16_000).let { r ->
        for (i in 0 until rate) r.add(sin(2 * PI * hz * i / rate).toFloat())
        r.finish()
    }

    @Test
    fun `keeps a voice in place and at its level`() {
        for (rate in listOf(44_100, 48_000, 16_000, 8_000, 22_050)) {
            val out = resample(rate, 440.0)
            assertThat(abs(out.size - 16_000)).isAtMost(2)
            for (i in 200 until 15_800) assertThat(out[i]).isWithin(0.02f).of(sin(2 * PI * 440 * i / 16_000).toFloat())
        }
    }

    @Test
    fun `removes what would fold down`() {
        val out = resample(44_100, 11_000.0)
        assertThat(sqrt(out.drop(200).dropLast(200).map { it * it }.average())).isLessThan(0.01)
    }
}
