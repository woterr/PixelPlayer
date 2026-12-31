package com.theveloper.pixelplay.data.playback

import com.google.common.truth.Truth.assertThat
import com.theveloper.pixelplay.data.playback.haptics.Beat
import com.theveloper.pixelplay.data.playback.haptics.BeatDetector
import com.theveloper.pixelplay.data.playback.haptics.SinkClock
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random
import org.junit.jupiter.api.Test

class BeatDetectorTest {
    private val rate = 48_000

    private fun beats(seconds: Int, sound: (Double) -> Double): List<Beat> {
        val found = mutableListOf<Beat>()
        val detector = BeatDetector(rate, found::add)
        for (i in 0 until seconds * rate) detector.add(sound(i.toDouble() / rate).toFloat(), i * 1_000_000L / rate)
        return found.sortedBy { it.timeUs }
    }

    private fun tone(hz: Double, t: Double) = sin(2 * PI * hz * t)
    private fun kick(t: Double, every: Double, decay: Double = 18.0) = (t % every).let { tone(55.0, it) * exp(-decay * it) }

    private fun assertOnTime(found: List<Beat>, first: Double, every: Double, count: Int) {
        assertThat(found).hasSize(count)
        found.forEachIndexed { i, beat -> assertThat(abs(beat.timeUs / 1e6 - (first + i * every))).isLessThan(0.025) }
    }

    @Test
    fun `every kick is found on time under chords and hats`() {
        val noise = Random(1)
        val found = beats(8) { t ->
            0.6 * kick(t, 0.5) + 0.1 * tone(220.0, t) + 0.1 * tone(330.0, t) + 0.02 * noise.nextDouble(-1.0, 1.0)
        }.filter { it.kind == Beat.Kind.KICK }
        assertOnTime(found, 0.0, 0.5, 16)
    }

    @Test
    fun `quiet music counts too`() {
        val found = beats(6) { t -> 0.04 * kick(t, 0.5) }.filter { it.kind == Beat.Kind.KICK }
        assertOnTime(found, 0.0, 0.5, 12)
    }

    @Test
    fun `a snare is told from a kick`() {
        val noise = Random(2)
        val found = beats(8) { t ->
            val snare = ((t + 0.5) % 1.0).let { exp(-25.0 * it) }
            0.6 * kick(t, 1.0) + 0.4 * snare * noise.nextDouble(-1.0, 1.0)
        }
        val snares = found.filter { it.kind == Beat.Kind.SNARE && it.timeUs > 100_000 }
        assertOnTime(snares, 0.5, 1.0, 8)
        assertOnTime(found.filter { it.kind == Beat.Kind.KICK }, 0.0, 1.0, 8)
    }

    @Test
    fun `a long bass note lasts longer than a short kick`() {
        val long = beats(4) { t -> 0.6 * kick(t, 1.0, decay = 2.0) }.first { it.timeUs > 500_000 }
        val short = beats(4) { t -> 0.6 * kick(t, 1.0, decay = 40.0) }.first { it.timeUs > 500_000 }
        assertThat(long.lengthMs).isGreaterThan(short.lengthMs + 30)
    }

    @Test
    fun `accents are clearly stronger, even when nearly as loud`() {
        val found = beats(8) { t -> (if (t % 1.0 < 0.5) 0.6 else 0.48) * kick(t, 0.5) }.drop(4)
        val (accents, others) = found.partition { it.timeUs % 1_000_000 < 250_000 || it.timeUs % 1_000_000 > 900_000 }
        assertThat(accents.minOf { it.strength }).isGreaterThan(others.maxOf { it.strength } + 0.4f)
        // All alike: none is made weak.
        assertThat(beats(8) { t -> 0.6 * kick(t, 0.5) }.minOf { it.strength }).isGreaterThan(0.85f)
    }

    @Test
    fun `held notes and silence do not beat`() {
        assertThat(beats(5) { t -> 0.5 * tone(60.0, t) }.size).isAtMost(1)
        assertThat(beats(3) { 0.0 }).isEmpty()
    }

    @Test
    fun `the clock follows the speaker, speed and pauses`() {
        var now = 0L
        val clock = SinkClock { now }
        assertThat(clock.millisUntil(1_000_000)).isNull()
        clock.isRunning = true
        clock.update(500_000)
        assertThat(clock.millisUntil(1_000_000)).isEqualTo(500)
        now += 100_000_000
        assertThat(clock.millisUntil(1_000_000)).isEqualTo(400)
        clock.speed = 2f
        assertThat(clock.millisUntil(1_000_000)).isEqualTo(150)
        clock.isRunning = false
        assertThat(clock.millisUntil(1_000_000)).isNull()
    }
}
