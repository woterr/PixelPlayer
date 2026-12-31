package com.theveloper.pixelplay.presentation.viewmodel

import com.google.common.truth.Truth.assertThat
import com.theveloper.pixelplay.data.model.SearchFilterType
import com.theveloper.pixelplay.data.model.SearchResultItem
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.repository.MusicRepository
import com.theveloper.pixelplay.data.youtube.YouTubeRepository
import com.theveloper.pixelplay.data.youtube.YouTubeSearchCategory
import com.theveloper.pixelplay.data.youtube.YouTubeSearchResult
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SearchStateHolderTest {
    private val library = mockk<MusicRepository>()
    private val youTube = mockk<YouTubeRepository>()

    private fun song(id: String) = Song.emptySong().copy(id = id, title = id)
    private fun local(vararg ids: String) = ids.map { SearchResultItem.SongItem(song(it)) }

    private fun TestScope.holder(): SearchStateHolder {
        // Never completes, like the database query it stands for.
        every { library.searchAll(any(), any()) } returns MutableStateFlow(local("mine"))
        coEvery { youTube.search(any(), any()) } returns YouTubeSearchResult(listOf(song("mine"), song("theirs")))
        coEvery { youTube.searchSuggestions(any()) } returns listOf("one two")
        return SearchStateHolder(library, youTube).also {
            it.initialize(backgroundScope)
            runCurrent() // starts listening, as it does at once on the main dispatcher
        }
    }

    private fun TestScope.settle() { advanceTimeBy(400); runCurrent() }

    @Test
    fun `searching ends once both sources answered and duplicates are listed once`() = runTest {
        val holder = holder()
        holder.performSearch(" one ")
        assertThat(holder.isSearching.value).isTrue()
        settle()
        assertThat(holder.isSearching.value).isFalse()
        assertThat(holder.searchResults.value.map { (it as SearchResultItem.SongItem).song.id }).containsExactly("mine", "theirs").inOrder()
        assertThat(holder.suggestions.value).containsExactly("one two")
        coVerify { youTube.search("one", YouTubeSearchCategory.ALL) }
    }

    @Test
    fun `library results do not wait for YouTube`() = runTest {
        val holder = holder()
        val answer = CompletableDeferred<YouTubeSearchResult>()
        coEvery { youTube.search(any(), any()) } coAnswers { answer.await() }
        holder.performSearch("one"); settle()
        assertThat(holder.searchResults.value).hasSize(1)
        assertThat(holder.isSearching.value).isTrue()
        answer.complete(YouTubeSearchResult()); runCurrent()
        assertThat(holder.isSearching.value).isFalse()
    }

    @Test
    fun `YouTube results wait for the library, which goes above them`() = runTest {
        val holder = holder()
        val rows = MutableSharedFlow<List<SearchResultItem>>()
        every { library.searchAll(any(), any()) } returns rows
        holder.performSearch("one"); settle()
        assertThat(holder.searchResults.value).isEmpty()
        assertThat(holder.isSearching.value).isTrue()
        rows.emit(local("mine")); runCurrent()
        assertThat(holder.searchResults.value).hasSize(2)
        assertThat(holder.isSearching.value).isFalse()
    }

    @Test
    fun `offline is reported and cleared by the next search`() = runTest {
        val holder = holder()
        coEvery { youTube.search(any(), any()) } throws IOException("offline")
        holder.performSearch("one"); settle()
        assertThat(holder.isYouTubeUnreachable.value).isTrue()
        assertThat(holder.searchResults.value).hasSize(1)
        assertThat(holder.isSearching.value).isFalse()
        holder.performSearch("two")
        assertThat(holder.isYouTubeUnreachable.value).isFalse()
    }

    @Test
    fun `only the last of several quick queries is searched, in the chosen category`() = runTest {
        val holder = holder()
        holder.updateSearchFilter(SearchFilterType.ALBUMS)
        listOf("a", "ab", "abc").forEach { holder.performSearch(it); advanceTimeBy(100) }
        settle()
        coVerify(exactly = 1) { youTube.search(any(), any()) }
        coVerify { youTube.search("abc", YouTubeSearchCategory.ALBUMS) }
        holder.performSearch("")
        assertThat(holder.searchResults.value).isEmpty()
        assertThat(holder.isSearching.value).isFalse()
    }
}
