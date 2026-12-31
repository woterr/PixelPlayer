package com.theveloper.pixelplay.data.mix

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.google.common.truth.Truth.assertThat
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.playback.AutoplayRadio
import com.theveloper.pixelplay.data.repository.MusicRepository
import com.theveloper.pixelplay.data.stats.PlaybackStatsRepository
import com.theveloper.pixelplay.data.youtube.InnerTubeClient
import com.theveloper.pixelplay.data.youtube.YouTubeRepository
import com.theveloper.pixelplay.data.youtube.YouTubeTrack
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.io.File
import java.io.IOException
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class DailyMixRepositoryTest {
    @TempDir
    lateinit var folder: File

    private val songs = (0 until 40).map {
        Song.emptySong().copy(id = "$it", title = "Song $it", artist = "Artist ${it % 20}", album = "A$it", albumId = it.toLong(), duration = 200_000)
    }
    private val new = Song.emptySong().copy(
        id = "-15", title = "Unheard", artist = "Someone", album = "B", albumId = 99, duration = 180_000,
        contentUriString = "ytmusic://abc?tt=Unheard&ta=Someone", albumArtUriString = "https://art",
    )
    private val now = System.currentTimeMillis()
    private val music = mockk<MusicRepository> {
        coEvery { getListenableSongsOnce() } returns songs
        coEvery { getFavoriteSongIdsOnce() } returns emptySet()
        // Only what the library knows, so never the song that was not played yet.
        every { getSongsByIds(any()) } answers { flowOf(songs.filter { it.id in firstArg<List<String>>() }) }
    }
    private val stats = mockk<PlaybackStatsRepository> {
        coEvery { exportEventsForBackup() } returns songs.map { PlaybackStatsRepository.PlaybackEvent(it.id, now - 3 * 86_400_000L, 190_000) }
    }
    private val radio = mockk<AutoplayRadio>()
    private val youTube = mockk<YouTubeRepository> {
        every { homeMixEnabled } returns flowOf(false)
        every { songFromUri(new.contentUriString, "https://art", 180_000) } returns new
    }

    private val store by lazy { PreferenceDataStoreFactory.create { File(folder, "${System.nanoTime()}.preferences_pb") } }
    private val charts = (0 until 40).map { new.copy(id = "-10$it", title = "Hit $it", artist = "Star $it", contentUriString = "ytmusic://h$it") }
    private val innerTube = mockk<InnerTubeClient> { coEvery { fetchCharts(any()) } returns charts.map { YouTubeTrack(it.id, it.title, it.artist) } }

    private fun repository() = DailyMixRepository(store, music, stats, radio, youTube, innerTube, SkipLog(store))

    /** As if new songs had been looked for an hour ago. */
    private suspend fun anHourPasses() {
        val key = stringPreferencesKey("todays_mix")
        store.edit { it[key] = it[key]!!.replace(Regex(""""lookedAt":\d+"""), """"lookedAt":${now - 3_600_000}""") }
    }

    @Test
    fun `popular songs from before the library was read make way for it`(): Unit = runBlocking {
        every { youTube.toSong(any()) } answers { charts.first { it.id == firstArg<YouTubeTrack>().videoId } }
        coEvery { radio.next(any(), any(), any()) } returns listOf(new)
        coEvery { music.getListenableSongsOnce() } returns emptyList()
        val repository = repository()
        assertThat(repository.today()!!.kind).isEqualTo(MixKind.POPULAR)

        coEvery { music.getListenableSongsOnce() } returns songs
        val mix = repository.today(libraryChanged = true)!!
        assertThat(mix.kind).isEqualTo(MixKind.PERSONAL)
        assertThat(mix.songs).containsNoneIn(charts)
    }

    @Test
    fun `a mix made offline keeps its songs and gets the new ones later`(): Unit = runBlocking {
        coEvery { radio.next(any(), any(), any()) } throws IOException("offline")
        val repository = repository()
        val offline = repository.today()!!.songs

        coEvery { stats.exportEventsForBackup() } returns offline.take(15).map { PlaybackStatsRepository.PlaybackEvent(it.id, now, 190_000) }
        anHourPasses()
        assertThat(repository.today()!!.songs).isEqualTo(offline)

        coEvery { radio.next(any(), any(), any()) } returns listOf(new)
        anHourPasses()
        val online = repository.today()!!.songs
        assertThat(online).contains(new)
        assertThat(online.zip(offline).count { (a, b) -> a != b }).isEqualTo(1)
    }

    @Test
    fun `a song never played is still there after a restart`(): Unit = runBlocking {
        coEvery { radio.next(any(), any(), any()) } returns listOf(new)
        val repository = repository()
        val made = repository.today()!!
        assertThat(made.songs).contains(new)
        assertThat(repository.current()).isEqualTo(made)
        assertThat(repository.today()).isEqualTo(made)
        coVerify(exactly = 3) { radio.next(any(), any(), any()) }
    }

    @Test
    fun `without a connection there is a full mix`(): Unit = runBlocking {
        coEvery { radio.next(any(), any(), any()) } throws IOException("offline")
        assertThat(repository().today()!!.songs).hasSize(30)
    }

    @Test
    fun `a removed song stays out and a requested mix stays in`(): Unit = runBlocking {
        coEvery { radio.next(any(), any(), any()) } returns listOf(new)
        val repository = repository()
        repository.today()
        repository.remove(new.id)
        assertThat(repository.current()!!.songs).doesNotContain(new)
        assertThat(repository.today(another = true)!!.songs).doesNotContain(new)

        repository.replace(songs.take(4))
        assertThat(repository.today(libraryChanged = true)!!.songs).containsExactlyElementsIn(songs.take(4)).inOrder()
    }
}
