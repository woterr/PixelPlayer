package com.theveloper.pixelplay.data.lyrics.alignment

import com.theveloper.pixelplay.data.model.Lyrics
import com.theveloper.pixelplay.data.model.SyncedLine
import com.theveloper.pixelplay.data.model.SyncedWord
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class WordTimingSynthesizerTest {

    @Test
    fun `places word starts on detected onsets`() {
        val words = WordTimingSynthesizer.synthesizeLine(
            lineStartMs = 1_000,
            lineEndMs = 3_000,
            line = "one two three",
            onsetsMs = listOf(1_000L, 1_700L, 2_400L),
        )

        assertEquals(listOf("one", "two", "three"), words.map { it.word })
        assertEquals(1_000, words[0].time)
        assertEquals(1_700, words[1].time)
        assertEquals(2_400, words[2].time)
        assertEquals(700, words[0].durationMs)
        assertEquals(700, words[1].durationMs)
        assertEquals(600, words[2].durationMs)
        assertTrue(words.all { it.startsNewWord })
    }

    @Test
    fun `distributes words by syllable count when there are no onsets`() {
        val words = WordTimingSynthesizer.synthesizeLine(
            lineStartMs = 0,
            lineEndMs = 2_000,
            line = "hello beautiful world",
            onsetsMs = emptyList(),
        )

        assertEquals(3, words.size)
        assertEquals(0, words[0].time)
        assertTrue(words[1].time in 600..800) { "second word start was ${words[1].time}" }
        assertTrue(words[2].time in 1_400..1_700) { "third word start was ${words[2].time}" }
        assertTrue(words.all { it.durationMs > 0 })
    }

    @Test
    fun `keeps provider word timing when filling a lyrics object`() {
        val providerLine = SyncedLine(
            time = 0,
            line = "hello",
            words = listOf(SyncedWord(time = 0, word = "hello", durationMs = 500)),
        )
        val plainLine = SyncedLine(time = 1_000, line = "world")
        val lyrics = Lyrics(synced = listOf(providerLine, plainLine))

        val result = WordTimingSynthesizer.synthesize(
            lyrics = lyrics,
            onsetsForLine = { _, _, _ -> listOf(1_020L) },
        )

        assertEquals(providerLine.words, result.synced?.get(0)?.words)
        assertEquals("world", result.synced?.get(1)?.words?.firstOrNull()?.word)
    }

    @Test
    fun `estimates English syllables`() {
        assertEquals(2, WordTimingSynthesizer.estimateSyllables("hello"))
        assertEquals(1, WordTimingSynthesizer.estimateSyllables("world"))
        assertEquals(3, WordTimingSynthesizer.estimateSyllables("beautiful"))
        assertEquals(1, WordTimingSynthesizer.estimateSyllables("the"))
        assertEquals(2, WordTimingSynthesizer.estimateSyllables("music"))
    }
}
