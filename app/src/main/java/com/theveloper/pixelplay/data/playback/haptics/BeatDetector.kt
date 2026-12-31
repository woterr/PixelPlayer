package com.theveloper.pixelplay.data.playback.haptics

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/** Something in the music worth feeling. */
data class Beat(
    /** When it starts, in the time of the samples given to [BeatDetector.add]. */
    val timeUs: Long,
    val kind: Kind,
    /** From 0 to 1: how hard it hits next to the beats before it. */
    val strength: Float,
    /** How long it stays loud. A long bass note is felt longer than a short kick. */
    val lengthMs: Int,
) {
    enum class Kind { KICK, SNARE }
}

/**
 * Finds drums in music: a sudden rise in the lowest notes is a kick or a plucked bass, one in the
 * upper middle a snare or a clap. A held note does not rise, so it is not a beat.
 */
class BeatDetector(sampleRate: Int, private val onBeat: (Beat) -> Unit) {
    private val hopSize = (sampleRate / HOPS_PER_SECOND).coerceAtLeast(1)
    private val lowFilters = arrayOf(Filter.lowPass(sampleRate, 120f), Filter.lowPass(sampleRate, 120f))
    private val highFilters = arrayOf(
        Filter.highPass(sampleRate, 1_800f), Filter.highPass(sampleRate, 1_800f), Filter.lowPass(sampleRate, 6_000f),
    )
    private val low = Band(minRise = 0.2f, minLevel = 0.3f, gapHops = 11, holdHops = 12)
    private val high = Band(minRise = 0.35f, minLevel = 0.5f, gapHops = 11, holdHops = 3)

    private var hop = 0L
    private var filled = 0
    private var lowEnergy = 0f
    private var highEnergy = 0f

    /** [sample] is mono, from -1 to 1. */
    fun add(sample: Float, timeUs: Long) {
        var l = sample
        for (filter in lowFilters) l = filter.run(l)
        var h = sample
        for (filter in highFilters) h = filter.run(h)
        lowEnergy += l * l
        highEnergy += h * h
        if (++filled < hopSize) return

        val lowBeat = low.push(hop, timeUs, sqrt(lowEnergy / hopSize))
        val highBeat = high.push(hop, timeUs, sqrt(highEnergy / hopSize))
        if (lowBeat) onBeat(Beat(low.startUs, Beat.Kind.KICK, low.strength, low.length * MS_PER_HOP))
        // The click of a kick reaches up here too, and is felt already.
        if (highBeat && kotlin.math.abs(high.startHop - low.startHop) > 6) {
            onBeat(Beat(high.startUs, Beat.Kind.SNARE, high.strength, high.length * MS_PER_HOP))
        }
        hop++
        filled = 0
        lowEnergy = 0f
        highEnergy = 0f
    }

    private class Band(
        private val minRise: Float,
        private val minLevel: Float,
        private val gapHops: Int,
        private val holdHops: Int,
    ) {
        private val recent = FloatArray(4)
        private var last = 0f
        private var peak = 0f
        private var longPeak = 0f
        private var usualRise = 0f
        private val before = FloatArray(16)
        private var beats = 0
        private var loudest = 0f
        private var isOpen = false

        var startHop = -1_000L
            private set
        var startUs = 0L
            private set
        var strength = 0f
            private set
        var length = 0
            private set

        /** True when a beat is complete; it is then described by the fields above. */
        fun push(hop: Long, timeUs: Long, rms: Float): Boolean {
            // Low notes swing within one hop, so two are taken together.
            val level = (rms + last) / 2f
            last = rms
            peak = max(level, peak * PEAK_DECAY)
            longPeak = max(level, longPeak * LONG_PEAK_DECAY)
            var floor = level
            for (value in recent) floor = minOf(floor, value)
            recent[(hop % recent.size).toInt()] = level
            if (peak < SILENCE) return false

            val rise = (level - floor) / peak
            val starts = rise > max(minRise, usualRise * 2.2f) && level > peak * minLevel && hop - startHop >= gapHops
            usualRise = usualRise * 0.985f + rise * 0.015f

            var done = false
            if (isOpen) {
                loudest = max(loudest, level)
                val hops = (hop - startHop).toInt()
                if (starts || hops >= holdHops || level < loudest * 0.45f) {
                    isOpen = false
                    done = true
                    length = hops
                    strength = rate(loudest)
                }
            }
            // The next one opens a hop later when it cuts this one off; its rise lasts longer than that.
            if (starts && !done) {
                isOpen = true
                startHop = hop
                startUs = timeUs - 1_000_000L / HOPS_PER_SECOND
                loudest = level
            }
            return done
        }

        /**
         * Mastered music keeps its beats almost equally loud. Compared with the last ones, small
         * differences become clear: the accent of a bar, or a verse after a chorus.
         */
        private fun rate(loudness: Float): Float {
            before[beats++ % before.size] = loudness
            val known = before.take(minOf(beats, before.size))
            val softest = known.min()
            val hardest = known.max()
            val plain = (loudness / longPeak).coerceIn(0f, 1f)
            if (hardest - softest < hardest * 0.08f) return plain
            return (plain + (loudness - softest) / (hardest - softest)) / 2f
        }
    }

    private class Filter(private val b0: Float, private val b1: Float, private val b2: Float, private val a1: Float, private val a2: Float) {
        private var z1 = 0f
        private var z2 = 0f

        fun run(x: Float): Float {
            val y = b0 * x + z1
            z1 = b1 * x - a1 * y + z2
            z2 = b2 * x - a2 * y
            return y
        }

        companion object {
            fun lowPass(rate: Int, hz: Float) = build(rate, hz) { c -> floatArrayOf((1 - c) / 2, 1 - c, (1 - c) / 2) }
            fun highPass(rate: Int, hz: Float) = build(rate, hz) { c -> floatArrayOf((1 + c) / 2, -(1 + c), (1 + c) / 2) }

            private fun build(rate: Int, hz: Float, top: (Float) -> FloatArray): Filter {
                val w = 2f * PI.toFloat() * hz.coerceAtMost(rate * 0.45f) / rate
                val c = cos(w)
                val alpha = sin(w) / (2f * 0.7071f)
                val b = top(c)
                val a0 = 1f + alpha
                return Filter(b[0] / a0, b[1] / a0, b[2] / a0, -2f * c / a0, (1f - alpha) / a0)
            }
        }
    }

    private companion object {
        const val HOPS_PER_SECOND = 100
        const val MS_PER_HOP = 1_000 / HOPS_PER_SECOND
        /** Halves in about 3.5 seconds, so a quiet verse is felt soon after a loud chorus. */
        const val PEAK_DECAY = 0.998f
        /** Halves in about 14 seconds, so a verse stays softer than the chorus before it. */
        const val LONG_PEAK_DECAY = 0.9995f
        const val SILENCE = 0.004f
    }
}
