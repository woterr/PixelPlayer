package com.theveloper.pixelplay.data.lyrics.ml

import com.google.common.truth.Truth.assertThat
import com.theveloper.pixelplay.data.jam.JamLyricsCodec
import com.theveloper.pixelplay.data.model.Lyrics
import com.theveloper.pixelplay.data.model.SyncedLine
import com.theveloper.pixelplay.presentation.components.resolveLetterFillProgress
import com.theveloper.pixelplay.utils.LyricsUtils
import org.junit.jupiter.api.Test

class LyricsTimerTest {
    private val vocabulary = CtcVocabulary.parse(
        (listOf("<s> 0", "<pad> 1", "</s> 2", "<unk> 3", "  4") + ("abcdefghijklmnopqrstuvwxyz'éकषमत".map { it.toString() } + listOf("ा", "्", "ि"))
            .mapIndexed { i, c -> "$c ${i + 5}" }).asSequence()
    )

    /** Token n is sung at frame 10 n, for 2 frames. */
    private fun LyricsTimer.evenly() = CtcAlignment(
        IntArray(tokens.size) { it * 10 }, IntArray(tokens.size) { it * 10 + 2 }, FloatArray(tokens.size) { -0.1f },
    )

    @Test
    fun `reads the vocabulary with its space`() {
        assertThat(vocabulary.spaceId).isEqualTo(4)
        assertThat(vocabulary.idOf('A')).isEqualTo(5)
        assertThat(vocabulary.idOf('’')).isEqualTo(vocabulary.idOf('\''))
        assertThat(vocabulary.idOf('ê')).isEqualTo(vocabulary.idOf('e'))
        assertThat(vocabulary.idOf(',')).isNull()
        assertThat(vocabulary.idOf('ा')).isNotNull()
    }

    @Test
    fun `times plain lyrics and leaves out section titles`() {
        val timer = LyricsTimer(Lyrics(plain = listOf("[Chorus]", "Hi, you", "", "— no")), vocabulary)
        assertThat(timer.lineStarts()).isNull()
        assertThat(timer.tokens.map { it.line }).containsExactly(0, 0, 0, 0, 0, 1, 1).inOrder()
        val lines = timer.apply(timer.evenly())
        assertThat(lines.map { it.line }).containsExactly("Hi, you", "— no").inOrder()
        val (hi, you) = lines[0].words!!
        assertThat(hi.word).isEqualTo("Hi,")
        assertThat(hi.time).isEqualTo(0)
        assertThat(hi.letters!!.take(2)).containsExactly(0, 200).inOrder()
        assertThat(hi.durationMs).isEqualTo(400)
        assertThat(you.time).isEqualTo(400)
        // The dash is not sung; it lights up with what follows.
        assertThat(lines[1].words!!.map { it.time }).containsExactly(1000, 1000)
    }

    @Test
    fun `keeps instrumental lines of synced lyrics and offers its times as a hint`() {
        val timer = LyricsTimer(Lyrics(synced = listOf(SyncedLine(0, "♪"), SyncedLine(2_000, "ab"), SyncedLine(4_000, "c"))), vocabulary)
        assertThat(timer.lineStarts()!!.toList()).containsExactly(100, 200).inOrder()
        assertThat(timer.apply(timer.evenly()).map { it.line }).containsExactly("♪", "ab", "c")
    }

    @Test
    fun `drops lines that are not kept`() {
        val timer = LyricsTimer(Lyrics(plain = listOf("ab", "cd", "ef")), vocabulary)
        assertThat(timer.apply(timer.evenly()) { it != 1 }.map { it.line }).containsExactly("ab", "ef").inOrder()
        assertThat(timer.lineConfidence(timer.evenly())).hasSize(3)
    }

    @Test
    fun `letter times survive being stored`() {
        for (text in listOf("Hello, you're here", "क्षमा मत", "(oh) no!")) {
            val timer = LyricsTimer(Lyrics(plain = listOf(text)), vocabulary)
            val before = timer.apply(timer.evenly())
            val after = LyricsUtils.parseLyrics("[by:PixelPlayer, written on device]\n" + JamLyricsCodec.encode(Lyrics(synced = before), letters = true)).synced!!
            assertThat(after.single().line).isEqualTo(text)
            val pairs = before.single().words!!.zip(after.single().words!!)
            assertThat(after.single().words).hasSize(before.single().words!!.size)
            for ((old, new) in pairs) {
                assertThat(new.word).isEqualTo(old.word)
                assertThat(new.time).isEqualTo(old.time)
                assertThat(new.durationMs).isEqualTo(old.durationMs)
                assertThat(new.startsNewWord).isTrue()
                assertThat(new.letters).hasSize(new.word.length)
                old.word.indices.filter { old.word[it].isLetterOrDigit() }.forEach {
                    assertThat(new.letters!![it]).isEqualTo(old.letters!![it])
                }
            }
        }
    }

    @Test
    fun `audio files and jams get word times only`() {
        val timer = LyricsTimer(Lyrics(plain = listOf("Hello you")), vocabulary)
        val raw = JamLyricsCodec.encode(Lyrics(synced = timer.apply(timer.evenly())))
        assertThat(raw).isEqualTo("[00:00.00]<00:00.00>Hello <00:01.00>you")
    }

    @Test
    fun `fills letter by letter`() {
        val word = LyricsTimer(Lyrics(plain = listOf("abcd")), vocabulary).let { it.apply(it.evenly()) }.single().words!!.single()
        assertThat(resolveLetterFillProgress(word, -50)).isEqualTo(0f)
        assertThat(resolveLetterFillProgress(word, 100)).isWithin(0.001f).of(0.125f)
        assertThat(resolveLetterFillProgress(word, 200)).isWithin(0.001f).of(0.25f)
        assertThat(resolveLetterFillProgress(word, 9_000)).isEqualTo(1f)
        // Two letters with one time fill as one.
        val pair = word.copy(letters = listOf(0, 0, 200, 200), durationMs = 400)
        assertThat(resolveLetterFillProgress(pair, 100)).isWithin(0.001f).of(0.25f)
        assertThat(resolveLetterFillProgress(pair, 300)).isWithin(0.001f).of(0.75f)
        assertThat(resolveLetterFillProgress(word.copy(letters = null), 100)).isNull()
    }
}
