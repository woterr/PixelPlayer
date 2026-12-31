package com.theveloper.pixelplay.data.lyrics.ml

import com.google.common.truth.Truth.assertThat
import kotlin.math.ln
import org.junit.jupiter.api.Test

class CtcAlignerTest {
    // 0 blank, 1 space, 2.. letters
    private fun emissions(heard: List<Int>, columns: IntArray): CtcEmissions {
        val collector = CtcAligner.Collector(columns, blankId = 0, spaceId = 1, expectedFrames = 4)
        for (id in heard) collector.add(FloatArray(6) { if (it == id) ln(0.9f) else ln(0.02f) })
        return collector.build()
    }

    private fun tokens(vararg idToLine: Pair<Int, Int>) = idToLine.map { CtcToken(it.first, it.second) }

    @Test
    fun `finds where each letter is sung`() {
        val result = CtcAligner.align(emissions(listOf(0, 2, 2, 0, 3, 0, 0, 4), intArrayOf(2, 3, 4)), tokens(2 to 0, 3 to 0, 4 to 0))!!
        assertThat(result.start.toList()).containsExactly(1, 4, 7).inOrder()
        assertThat(result.end.toList()).containsExactly(3, 5, 8).inOrder()
        assertThat(result.confidence).isWithin(0.01f).of(ln(0.9f))
    }

    @Test
    fun `keeps a double letter apart`() {
        val result = CtcAligner.align(emissions(listOf(2, 0, 2, 2, 0, 0), intArrayOf(2)), tokens(2 to 0, 2 to 0))!!
        assertThat(result.start.toList()).containsExactly(0, 2).inOrder()
    }

    @Test
    fun `skips singing between lines that is not in the lyrics`() {
        // "2" [5 5 5 5] "3": the fives are an ad-lib.
        val result = CtcAligner.align(emissions(listOf(2, 0, 5, 5, 5, 5, 0, 3, 0), intArrayOf(2, 3)), tokens(2 to 0, 3 to 1))!!
        assertThat(result.start.toList()).containsExactly(0, 7).inOrder()
        assertThat(result.end.toList()).containsExactly(1, 8).inOrder()
    }

    @Test
    fun `line times choose between two repeats`() {
        val heard = List(400) { if (it == 20 || it == 300) 2 else 0 }
        val at = { hint: Int -> CtcAligner.align(emissions(heard, intArrayOf(2)), tokens(2 to 0), intArrayOf(hint))!!.start[0] }
        assertThat(at(290)).isEqualTo(300)
    }

    @Test
    fun `gives up when the lyrics cannot fit`() {
        assertThat(CtcAligner.align(emissions(listOf(0, 0, 0), intArrayOf(2, 3)), tokens(2 to 0, 3 to 0))).isNull()
        assertThat(CtcAligner.align(emissions(listOf(0, 0, 0), intArrayOf(2)), emptyList())).isNull()
    }

    @Test
    fun `wrong lyrics score low`() {
        val result = CtcAligner.align(emissions(List(20) { 5 }, intArrayOf(2, 3)), tokens(2 to 0, 3 to 0))!!
        assertThat(result.confidence).isLessThan(-3f)
    }
}
