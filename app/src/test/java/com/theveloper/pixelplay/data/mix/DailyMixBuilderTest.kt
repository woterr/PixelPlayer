package com.theveloper.pixelplay.data.mix

import com.google.common.truth.Truth.assertThat
import com.theveloper.pixelplay.data.model.Song
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import org.junit.jupiter.api.Test

class DailyMixBuilderTest {
    private val now = LocalDateTime.of(2026, 12, 31, 18, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
    private val dayMs = 86_400_000L

    private fun song(id: String, artist: String, title: String = "Song $id", album: Long = id.hashCode().toLong(), streamed: Boolean = false) =
        Song.emptySong().copy(
            id = id, title = title, artist = artist, album = "Album $album", albumId = album, duration = 200_000,
            contentUriString = if (streamed) "ytmusic://$id" else "content://$id", genre = null,
        )

    private fun full(id: String, daysAgo: Int) = Listen(id, now - daysAgo * dayMs - 1, 190_000)
    private fun skip(id: String, daysAgo: Int) = Listen(id, now - daysAgo * dayMs - 1, 8_000)

    private fun builder(
        songs: List<Song>, listens: List<Listen> = emptyList(), liked: Set<String> = emptySet(), previous: Set<String> = emptySet(),
        hidden: Set<String> = emptySet(), day: Long = 100, salt: Int = 0,
    ) = DailyMixBuilder(songs, listens, liked, previous, hidden, day, salt, now)

    /** 20 artists with 5 streamed songs each, all played in the last weeks. */
    private val library = (0 until 100).map { song("s$it", "Artist ${it % 20}", streamed = true) }
    private val history = library.flatMapIndexed { i, s -> List(1 + i % 4) { full(s.id, 2 + (i + it) % 20) } }
    private val fresh = (0 until 40).map { Discovery(song("n$it", "New ${it % 15}", streamed = true), 1.0 - it / 40.0, "Artist 1") }

    private fun ids(mix: List<MixPick>) = mix.map { it.song.id }

    @Test
    fun `the mix holds still for the day and changes the next`() {
        val today = ids(builder(library, history).build(fresh))
        assertThat(ids(builder(library, history).build(fresh))).isEqualTo(today)

        val tomorrow = ids(builder(library, history, day = 101, previous = today.toSet()).build(fresh))
        assertThat(tomorrow.intersect(today.toSet()).size).isAtMost(12)
        val another = ids(builder(library, history, salt = 1, previous = today.toSet()).build(fresh))
        assertThat(another.intersect(today.toSet()).size).isAtMost(12)
    }

    @Test
    fun `it is half familiar and part new, with streamed songs held to the artist limit`() {
        val mix = builder(library, history).build(fresh)
        assertThat(mix).hasSize(30)
        assertThat(mix.count { it.reason == MixReason.NEW }).isEqualTo(9)
        assertThat(mix.groupingBy { it.song.artist }.eachCount().values.max()).isAtMost(3)
        mix.windowed(4).forEach { near -> assertThat(near.map { it.song.artist }.toSet()).hasSize(4) }
        assertThat(mix.take(2).map { it.reason }).containsExactly(MixReason.FAMILIAR, MixReason.FAMILIAR)
    }

    @Test
    fun `songs not heard for a month come back`() {
        val old = song("old", "Artist 1")
        val mix = builder(library + old, history + List(4) { full("old", 60 + it) }).build(fresh)
        assertThat(mix.single { it.song.id == "old" }.reason).isEqualTo(MixReason.REDISCOVERED)
    }

    @Test
    fun `one skip is forgiven and three in a row are not`() {
        val songs = (0 until 12).map { song("s$it", "Artist $it") }
        val plays = songs.map { full(it.id, 5) }
        assertThat(ids(builder(songs, plays + skip("s1", 2)).build(emptyList()))).contains("s1")
        val skipped = plays + skip("s1", 4) + skip("s1", 3) + skip("s1", 2)
        assertThat(ids(builder(songs, skipped).build(emptyList()))).doesNotContain("s1")
        assertThat(ids(builder(songs, skipped + full("s1", 1)).build(emptyList()))).contains("s1")
    }

    @Test
    fun `a file and its stream are one song, and the file is played`() {
        val songs = library + song("file", "Blur", "Song 2") + song("stream", "Blur", "Song 2 (Official Audio)", streamed = true)
        val mix = builder(songs, history + List(5) { full("stream", 3) }).build(emptyList())
        assertThat(ids(mix)).contains("file")
        assertThat(ids(mix)).doesNotContain("stream")
    }

    @Test
    fun `known and removed songs are not offered as new`() {
        val known = Discovery(song("other-id", "Artist 3", library[3].title, streamed = true), 1.0, null)
        val removed = Discovery(song("gone", "New X", streamed = true), 1.0, null)
        val mix = ids(builder(library, history, hidden = setOf("gone")).build(listOf(known, removed)))
        assertThat(mix).containsNoneOf("other-id", "gone")
        assertThat(mix).hasSize(30)
    }

    @Test
    fun `a library that was never played or has a single artist still gives a mix`() {
        assertThat(builder(library).isPersonal).isFalse()
        assertThat(builder(library).build(emptyList())).hasSize(30)
        assertThat(builder((0 until 12).map { song("s$it", "Only", album = 7) }).build(emptyList())).hasSize(12)
        assertThat(builder(emptyList()).build(fresh)).hasSize(30)
        assertThat(builder(emptyList()).build(emptyList())).isEmpty()
    }

    @Test
    fun `seeds are songs of different artists`() {
        val seeds = builder(library, history).seeds(3)
        assertThat(seeds.map { it.artist }.toSet()).hasSize(3)
        assertThat(builder(library).seeds(3)).isEmpty()
    }

    @Test
    fun `the day changes at four in the morning`() {
        fun day(hour: Int, date: LocalDate) = DailyMixBuilder.dayOf(date.atTime(hour, 0).toInstant(ZoneOffset.UTC).toEpochMilli(), ZoneOffset.UTC)
        val newYear = LocalDate.of(2027, 1, 1)
        assertThat(day(3, newYear)).isEqualTo(newYear.toEpochDay() - 1)
        assertThat(day(4, newYear)).isEqualTo(newYear.toEpochDay())
    }

    @Test
    fun `the description names only artists that are in it`() {
        val mix = TodaysMix(100, MixKind.PERSONAL, builder(library, history).build(fresh))
        assertThat(mix.mainArtists).hasSize(3)
        assertThat(mix.picks.filter { it.reason != MixReason.NEW }.map { it.song.artist }).containsAtLeastElementsIn(mix.mainArtists)
    }
}
