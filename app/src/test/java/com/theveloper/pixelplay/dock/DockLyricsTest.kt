package com.theveloper.pixelplay.dock

import com.google.common.truth.Truth.assertThat
import com.theveloper.pixelplay.data.model.SyncedLine
import com.theveloper.pixelplay.data.model.SyncedWord
import org.junit.jupiter.api.Test

class DockLyricsTest {
    private val timed = SyncedLine(
        time = 1_000,
        line = "Hey now",
        words = listOf(SyncedWord(1_000, "Hey", durationMs = 400), SyncedWord(2_000, "now", durationMs = 1_000)),
    )

    @Test
    fun `words fill as they are sung and wait in the gap between them`() {
        assertThat(sungCharacters(timed, null, 1_200)).isEqualTo(1.5f)
        assertThat(sungCharacters(timed, null, 1_800)).isEqualTo(3f)
        assertThat(sungCharacters(timed, null, 2_500)).isEqualTo(5.5f)
        assertThat(sungCharacters(timed, null, 9_000)).isEqualTo(7f)
    }

    @Test
    fun `a word without a length lasts until the next one`() {
        val line = SyncedLine(0, "a b", listOf(SyncedWord(0, "a"), SyncedWord(1_000, "b")))
        assertThat(sungCharacters(line, 1_400, 500)).isEqualTo(0.5f)
        assertThat(sungCharacters(line, 1_400, 1_200)).isEqualTo(2.5f)
    }

    @Test
    fun `a line without word times is lit at once`() {
        assertThat(sungCharacters(SyncedLine(0, "Hello"), null, 0)).isEqualTo(5f)
    }

    @Test
    fun `there is no line before the first one`() {
        assertThat(lineAt(listOf(timed), 500)).isEqualTo(-1)
        assertThat(lineAt(listOf(timed), 1_000)).isEqualTo(0)
    }

    @Test
    fun `cream stays muted when it is darkened`() {
        assertThat(tonedSaturation(1f, from = 0.88f, to = 0.42f)).isLessThan(0.45f)
        assertThat(tonedSaturation(0.8f, from = 0.3f, to = 0.3f)).isEqualTo(0.8f)
    }

    @Test
    fun `designs go around in both directions`() {
        assertThat(DockDesign.entries.last().step(1)).isEqualTo(DockDesign.entries.first())
        assertThat(DockDesign.entries.first().step(-1)).isEqualTo(DockDesign.entries.last())
    }
}
