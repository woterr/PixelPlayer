package com.theveloper.pixelplay.data.youtube

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class ArtistNamesTest {
    private fun match(name: String, vararg found: String) = artistNamed(name, found.toList()) { it }

    @Test
    fun `finds artists that are spelled a little differently`() {
        assertThat(match("Beyonce", "Beyoncé", "Rihanna")).isEqualTo("Beyoncé")
        assertThat(match("Guns N Roses", "Guns N' Roses", "Bon Jovi")).isEqualTo("Guns N' Roses")
        assertThat(match("Simon and Garfunkel", "Simon & Garfunkel", "Paul Simon")).isEqualTo("Simon & Garfunkel")
        assertThat(match("Beatles", "The Beatles", "John Lennon")).isEqualTo("The Beatles")
        assertThat(match("A.R. Rahman", "A. R. Rahman", "Harris Jayaraj", "A.R. Rahman")).isEqualTo("A.R. Rahman")
    }

    @Test
    fun `takes the first of several artists unless they are one`() {
        assertThat(match("Pritam, Arijit Singh", "Arijit Singh", "Pritam")).isEqualTo("Pritam")
        assertThat(match("Linkin Park feat. Jay-Z", "Fort Minor", "Linkin Park")).isEqualTo("Linkin Park")
        assertThat(match("Coldplay - Topic", "Coldplay", "BTS")).isEqualTo("Coldplay")
        assertThat(match("Tyler, The Creator", "Tyler", "Tyler, The Creator")).isEqualTo("Tyler, The Creator")
    }

    @Test
    fun `does not settle for somebody similar`() {
        assertThat(match("My Cousin's Band", "The Band", "Cousin")).isNull()
        assertThat(match("•", "Maroon 5")).isNull()
    }
}
