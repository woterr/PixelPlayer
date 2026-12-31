package com.theveloper.pixelplay.data.repository

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class SearchMatcherTest {
    private fun rank(query: String, title: String, vararg others: String) = SearchMatcher(query).rank(title, *others)

    @Test
    fun `words match in any order and across fields`() {
        assertThat(rank("weeknd blinding", "Blinding Lights", "The Weeknd", "After Hours")).isNotNull()
        assertThat(rank("levitating dua lipa", "Levitating", "Dua Lipa")).isNotNull()
        assertThat(rank("levitating adele", "Levitating", "Dua Lipa")).isNull()
    }

    @Test
    fun `better matches come first`() {
        val titles = listOf("Unhello", "Say Hello", "Hellogoodbye", "Hello Again", "Hello")
        val matcher = SearchMatcher("hello")
        assertThat(titles.rankedBy { matcher.rank(it) })
            .containsExactly("Hello", "Hello Again", "Hellogoodbye", "Say Hello", "Unhello").inOrder()
        assertThat(rank("adele", "Adele Live")!!).isLessThan(rank("adele", "Skyfall", "Adele")!!)
    }

    @Test
    fun `case accents and punctuation do not matter`() {
        assertThat(rank("beyonce", "Halo", "Beyoncé")).isNotNull()
        assertThat(rank("BEYONCÉ", "Halo", "beyonce")).isNotNull()
        assertThat(rank("dont stop", "Don’t Stop Believin'")).isNotNull()
        assertThat(rank("don't", "Dont")).isEqualTo(0)
        assertThat(rank("mo", "Mø")).isEqualTo(0)
        assertThat(rank("acdc", "Thunderstruck", "AC/DC")).isNotNull()
        assertThat(rank("ac dc", "Thunderstruck", "AC/DC")).isNotNull()
    }

    @Test
    fun `other scripts keep their vowel signs`() {
        assertThat(rank("तुम ही", "तुम ही हो")).isEqualTo(1)
        assertThat(rank("तम", "तुम ही हो")).isNull()
        assertThat(rank("사랑", "사랑했나봐")).isEqualTo(2)
        assertThat(rank("ПЕСНЯ", "песня")).isEqualTo(0)
    }

    @Test
    fun `names of symbols and wildcards are taken literally`() {
        assertThat(rank("!!!", "!!!")).isEqualTo(0)
        assertThat(rank("%", "Hello")).isNull()
        assertThat(rank("100%", "100% Pure Love")).isNotNull()
        assertThat(rank("   ", "Hello")).isNull()
    }

    @Test
    fun `the database only narrows by words it can compare`() {
        assertThat(SearchMatcher("Tum hiho").sqlToken).isEqualTo("hiho")
        assertThat(SearchMatcher("beyoncé").sqlToken).isEqualTo("beyonce")
        assertThat(SearchMatcher("तुम").sqlToken).isEmpty()
        assertThat(SearchMatcher("!!!").sqlToken).isEmpty()
    }
}
