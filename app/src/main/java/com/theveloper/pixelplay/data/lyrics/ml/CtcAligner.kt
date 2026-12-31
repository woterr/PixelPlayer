package com.theveloper.pixelplay.data.lyrics.ml

import java.nio.ByteBuffer
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max

/**
 * What the acoustic model heard, one row per 20 ms frame. Only the columns the lyrics
 * need are kept: a full row has ten thousand characters, a song uses a few dozen.
 */
class CtcEmissions(
    val frames: Int,
    /** Vocabulary id of each column. */
    val columns: IntArray,
    /** Log probabilities, `frames * columns.size`, row by row. */
    val logProbs: FloatArray,
    /** Log probability that nothing is being sung (CTC blank or a space). */
    val silence: FloatArray,
    /** Log probability of the likeliest character in each frame, whatever it is. */
    val best: FloatArray,
)

/** One character to place: its vocabulary id and the lyric line it belongs to. */
class CtcToken(val id: Int, val line: Int)

/** Start and end frame of every token, and how sure the model is: the log probability per token. */
class CtcAlignment(val start: IntArray, val end: IntArray, val score: FloatArray) {
    /** The median token. Around -0.1 to -3.5 for a correct alignment, below -5 for a wrong one. */
    val confidence: Float
        get() = if (score.isEmpty()) Float.NEGATIVE_INFINITY else score.sortedArray()[score.size / 2]
}

/**
 * Forced alignment: finds the likeliest way the given characters were sung, in order, over
 * the whole song. No line timings are needed. When there are some, they are used as a hint
 * that can be overruled, since online lyrics may be timed for another cut of the song.
 */
object CtcAligner {
    /** Between lines anything may be sung that is not in the lyrics; it costs this much per frame. */
    private const val UNKNOWN_VOCALS = -1f

    /** A pause within a line costs a little, or a line would stretch across a guitar solo. */
    private const val PAUSE = -0.05f

    /**
     * No letter counts as less likely than this. The model is so sure of itself that a single
     * misheard letter could otherwise outweigh a whole verse in the right place.
     */
    private const val UNLIKELIEST = -6.0
    private const val HINT_SLACK_FRAMES = 50
    private const val HINT_PENALTY = 4f
    private val FLOOR = exp(UNLIKELIEST)
    private const val IMPOSSIBLE = -1e30f

    /**
     * @param lineStarts start frame of every line, or null when unknown.
     * @return null when there are more characters than the song could hold.
     */
    fun align(emissions: CtcEmissions, tokens: List<CtcToken>, lineStarts: IntArray? = null): CtcAlignment? {
        val frames = emissions.frames
        val count = tokens.size
        if (count == 0 || frames < count * 2) return null

        // States alternate: silence, token 0, silence, token 1, ... silence.
        val states = 2 * count + 1
        val columnOf = HashMap<Int, Int>().apply { emissions.columns.forEachIndexed { i, id -> put(id, i) } }
        val column = IntArray(count) { requireNotNull(columnOf[tokens[it].id]) { "Token without emissions" } }
        // A character may follow the previous one directly, unless it is the same: then CTC
        // needs a silence between them to tell "ll" from a long "l".
        val mayFollow = BooleanArray(count) { it > 0 && tokens[it].id != tokens[it - 1].id }
        val opensLine = BooleanArray(count + 1) { it == 0 || it == count || tokens[it].line != tokens[it - 1].line }

        var score = FloatArray(states) { IMPOSSIBLE }
        var next = FloatArray(states)
        // Two bits per step to walk back: stayed, came from one state back, or from two.
        val rowBytes = (states + 3) / 4
        val back = ByteBuffer.allocateDirect(Math.multiplyExact(rowBytes, frames))
        val row = ByteArray(rowBytes)
        val width = emissions.columns.size
        val floored = FloatArray(width)

        for (frame in 0 until frames) {
            row.fill(0)
            val silence = ln(exp(emissions.silence[frame].toDouble()) + FLOOR).toFloat()
            for (i in 0 until width) {
                floored[i] = ln(exp(emissions.logProbs[frame * width + i].toDouble()) + FLOOR).toFloat()
            }
            val betweenLines = max(silence, UNKNOWN_VOCALS + emissions.best[frame])
            // States that could not have been reached yet, or could no longer finish.
            val first = max(0, states - 2 * (frames - frame) - 1)
            val last = minOf(states - 1, 2 * frame + 1)
            next.fill(IMPOSSIBLE)
            for (state in first..last) {
                val token = state shr 1
                val isToken = state and 1 == 1
                var from = score[state]
                var step = 0
                if (state > 0 && score[state - 1] > from) {
                    from = score[state - 1]
                    step = 1
                }
                if (isToken && mayFollow[token] && score[state - 2] > from) {
                    from = score[state - 2]
                    step = 2
                }
                if (frame == 0) from = if (state <= 1) 0f else IMPOSSIBLE
                val heard = when {
                    !isToken -> if (opensLine[token]) betweenLines else silence + PAUSE
                    else -> floored[column[token]] -
                        hintPenalty(frame, tokens[token].line, lineStarts)
                }
                next[state] = max(IMPOSSIBLE, from + heard)
                row[state shr 2] = (row[state shr 2].toInt() or (step shl ((state and 3) * 2))).toByte()
            }
            back.position(frame * rowBytes)
            back.put(row)
            val swap = score
            score = next
            next = swap
        }

        var state = if (score[states - 1] >= score[states - 2]) states - 1 else states - 2
        if (score[state] <= IMPOSSIBLE / 2) return null
        val start = IntArray(count) { -1 }
        val end = IntArray(count) { -1 }
        val sum = FloatArray(count)
        for (frame in frames - 1 downTo 0) {
            if (state and 1 == 1) {
                val token = state shr 1
                if (end[token] < 0) end[token] = frame + 1
                start[token] = frame
                sum[token] += emissions.logProbs[frame * width + column[token]]
            }
            val step = (back.get(frame * rowBytes + (state shr 2)).toInt() shr ((state and 3) * 2)) and 3
            state -= step
        }
        return CtcAlignment(start, end, FloatArray(count) { sum[it] / (end[it] - start[it]) })
    }

    private fun hintPenalty(frame: Int, line: Int, lineStarts: IntArray?): Float {
        if (lineStarts == null) return 0f
        val from = lineStarts[line] - HINT_SLACK_FRAMES
        val until = (lineStarts.getOrNull(line + 1) ?: return if (frame < from) HINT_PENALTY else 0f) + HINT_SLACK_FRAMES
        return if (frame < from || frame > until) HINT_PENALTY else 0f
    }

    /** Collects [CtcEmissions] from raw model output, chunk by chunk. */
    class Collector(private val columns: IntArray, private val blankId: Int, private val spaceId: Int, expectedFrames: Int) {
        private var logProbs = FloatArray(max(1, expectedFrames) * columns.size)
        private var silence = FloatArray(max(1, expectedFrames))
        private var best = FloatArray(max(1, expectedFrames))
        private var frames = 0

        fun add(logits: FloatArray) {
            if (frames == silence.size) {
                logProbs = logProbs.copyOf(logProbs.size * 2)
                silence = silence.copyOf(frames * 2)
                best = best.copyOf(frames * 2)
            }
            var highest = Float.NEGATIVE_INFINITY
            for (value in logits) if (value > highest) highest = value
            var total = 0.0
            // Anything 20 below the maximum adds less than a rounding error.
            for (value in logits) if (value > highest - 20f) total += exp((value - highest).toDouble())
            val norm = highest + ln(total).toFloat()
            for (i in columns.indices) logProbs[frames * columns.size + i] = logits[columns[i]] - norm
            silence[frames] = ln(exp((logits[blankId] - norm).toDouble()) + exp((logits[spaceId] - norm).toDouble()) + 1e-30).toFloat()
            best[frames] = highest - norm
            frames++
        }

        fun build() = CtcEmissions(frames, columns, logProbs, silence, best)
    }
}
