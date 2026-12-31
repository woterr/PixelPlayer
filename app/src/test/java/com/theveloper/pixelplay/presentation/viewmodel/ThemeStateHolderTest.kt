package com.theveloper.pixelplay.presentation.viewmodel

import android.net.Uri
import android.os.Trace
import com.google.common.truth.Truth.assertThat
import com.theveloper.pixelplay.data.preferences.ThemePreferencesRepository
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ThemeStateHolderTest {
    private val processor = mockk<ColorSchemeProcessor>()
    private val holder = ThemeStateHolder(processor, mockk<ThemePreferencesRepository>(relaxed = true))

    @BeforeEach
    fun setUp() {
        mockkStatic(Trace::class)
        every { Trace.beginSection(any()) } returns Unit
        every { Trace.endSection() } returns Unit
    }

    @AfterEach
    fun tearDown() = unmockkStatic(Trace::class)

    @Test
    fun `a slow request for an older cover does not replace the newer one`() = runTest {
        val old = mockk<ColorSchemePair>()
        val new = mockk<ColorSchemePair>()
        val oldReady = CompletableDeferred<Unit>()
        coEvery { processor.getOrGenerateColorScheme("old", any(), any(), any()) } coAnswers { oldReady.await(); old }
        coEvery { processor.getOrGenerateColorScheme("new", any(), any(), any()) } returns new

        launch { holder.extractAndGenerateColorScheme(uri("old"), "old") }
        runCurrent()
        holder.extractAndGenerateColorScheme(uri("new"), "new")
        oldReady.complete(Unit)
        runCurrent()

        assertThat(holder.currentAlbumArtUri.value).isEqualTo("new")
        assertThat(holder.currentAlbumArtColorSchemePair.value).isSameInstanceAs(new)
    }

    @Test
    fun `preloading the next cover does not cancel the current one`() = runTest {
        val current = mockk<ColorSchemePair>()
        val ready = CompletableDeferred<Unit>()
        coEvery { processor.getOrGenerateColorScheme("current", any(), any(), any()) } coAnswers { ready.await(); current }
        coEvery { processor.getOrGenerateColorScheme("next", any(), any(), any()) } returns mockk()

        launch { holder.extractAndGenerateColorScheme(uri("current"), "current") }
        runCurrent()
        holder.extractAndGenerateColorScheme(uri("next"), "current", isPreload = true)
        ready.complete(Unit)
        runCurrent()

        assertThat(holder.currentAlbumArtUri.value).isEqualTo("current")
    }

    private fun uri(value: String): Uri = mockk { every { this@mockk.toString() } returns value }
}
