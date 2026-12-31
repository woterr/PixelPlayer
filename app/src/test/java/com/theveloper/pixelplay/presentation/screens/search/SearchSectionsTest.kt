package com.theveloper.pixelplay.presentation.screens.search

import com.google.common.truth.Truth.assertThat
import com.theveloper.pixelplay.data.model.SearchFilterType
import com.theveloper.pixelplay.data.model.SearchResultItem
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.youtube.YouTubeCollection
import com.theveloper.pixelplay.presentation.screens.search.components.searchSections
import org.junit.jupiter.api.Test

class SearchSectionsTest {
    private val results = List(20) { SearchResultItem.SongItem(Song.emptySong().copy(id = "y$it"), fromYouTube = true) } +
        SearchResultItem.YouTubeItem(YouTubeCollection("UC1", "A", "", "A", null, YouTubeCollection.Kind.ARTIST)) +
        SearchResultItem.SongItem(Song.emptySong().copy(id = "mine"))

    @Test
    fun `the library leads and long lists are previews`() {
        val sections = searchSections(results, SearchFilterType.ALL)
        assertThat(sections.map { it.type to it.fromYouTube }).containsExactly(
            SearchFilterType.SONGS to false, SearchFilterType.SONGS to true, SearchFilterType.ARTISTS to true,
        ).inOrder()
        assertThat(sections[1].items).hasSize(6)
        assertThat(sections.map { it.hasMore }).containsExactly(false, true, false).inOrder()
    }

    @Test
    fun `one category lists everything`() {
        val songs = searchSections(results, SearchFilterType.SONGS).first { it.fromYouTube }
        assertThat(songs.items).hasSize(20)
        assertThat(songs.hasMore).isFalse()
    }
}
