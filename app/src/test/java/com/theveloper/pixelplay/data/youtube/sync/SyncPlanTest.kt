package com.theveloper.pixelplay.data.youtube.sync

import com.google.common.truth.Truth.assertThat
import com.theveloper.pixelplay.data.youtube.YouTubeRepository
import org.junit.jupiter.api.Test

class SyncPlanTest {
    private fun many(range: IntRange) = range.map { "v$it" }.toSet()

    @Test
    fun `a first sync keeps everything on both sides`() {
        assertThat(SyncPlan.of(null, setOf("a", "b"), setOf("b", "c"), thereIsComplete = true))
            .isEqualTo(SyncPlan(addHere = setOf("c"), addThere = setOf("a")))
    }

    @Test
    fun `later changes go both ways`() {
        // Known: a b c d. Here c was removed and x added; there d was removed and y added.
        val plan = SyncPlan.of(setOf("a", "b", "c", "d"), setOf("a", "b", "d", "x"), setOf("a", "b", "c", "y"), true)
        assertThat(plan).isEqualTo(SyncPlan(setOf("y"), setOf("d"), setOf("x"), setOf("c")))
    }

    @Test
    fun `a list that was only read in part removes nothing here`() {
        val plan = SyncPlan.of(setOf("a", "b", "c"), setOf("a", "b", "c"), setOf("a"), thereIsComplete = false)
        assertThat(plan).isEqualTo(SyncPlan())
    }

    @Test
    fun `an empty answer puts songs back instead of removing them`() {
        val plan = SyncPlan.of(setOf("a", "b"), setOf("a", "b"), emptySet(), thereIsComplete = true)
        assertThat(plan).isEqualTo(SyncPlan(addThere = setOf("a", "b")))
    }

    @Test
    fun `losing most of a long list on either side restores it`() {
        val all = many(1..100)
        assertThat(SyncPlan.of(all, many(1..10), all, true)).isEqualTo(SyncPlan(addHere = many(11..100)))
        assertThat(SyncPlan.of(all, all, many(1..10), true)).isEqualTo(SyncPlan(addThere = many(11..100)))
    }

    @Test
    fun `an agreed list has nothing left to do`() {
        val known = YouTubeLibrarySync.agreed(setOf("a", "b"), setOf("b", "a", "z"), stillToRemove = setOf("z"))
        assertThat(known).containsExactly("a", "b", "z")
        assertThat(SyncPlan.of(known, setOf("a", "b"), setOf("a", "b", "z"), true)).isEqualTo(SyncPlan(removeThere = setOf("z")))
    }

    @Test
    fun `a song without details still counts as present`() {
        val id = YouTubeRepository.songIdFor("video").toString()
        assertThat(YouTubeLibrarySync.videosIn(setOf(id), emptyList(), known = setOf("video", "gone"))).containsExactly("video")
    }
}
