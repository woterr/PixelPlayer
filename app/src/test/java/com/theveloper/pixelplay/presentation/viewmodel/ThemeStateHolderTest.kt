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
import kotlinx.coroutines.awaitCancellation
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

    @Test
    fun `a cover that cannot be read yet is tried again`() = runTest {
        val scheme = mockk<ColorSchemePair>()
        coEvery { processor.getOrGenerateColorScheme("late", any(), any(), any()) } returnsMany listOf(null, null, scheme)

        holder.extractAndGenerateColorScheme(uri("late"), "late")

        assertThat(holder.currentAlbumArtColorSchemePair.value).isSameInstanceAs(scheme)
    }

    @Test
    fun `a cancelled request does not throw away another one for the same cover`() = runTest {
        val scheme = mockk<ColorSchemePair>()
        val ready = CompletableDeferred<Unit>()
        coEvery { processor.getOrGenerateColorScheme("cover", any(), any(), any()) } coAnswers { ready.await(); scheme }

        launch { holder.extractAndGenerateColorScheme(uri("cover"), "cover") }
        val newest = launch { holder.extractAndGenerateColorScheme(uri("cover"), "cover") }
        runCurrent()
        newest.cancel()
        ready.complete(Unit)
        runCurrent()

        assertThat(holder.currentAlbumArtColorSchemePair.value).isSameInstanceAs(scheme)
    }

    @Test
    fun `a skipped song leaves the colors alone`() = runTest {
        val shown = mockk<ColorSchemePair>()
        coEvery { processor.getOrGenerateColorScheme("shown", any(), any(), any()) } returns shown
        coEvery { processor.getOrGenerateColorScheme("skipped", any(), any(), any()) } coAnswers { awaitCancellation() }
        holder.extractAndGenerateColorScheme(uri("shown"), "shown")

        val skipped = launch { holder.extractAndGenerateColorScheme(uri("skipped"), "skipped") }
        runCurrent()
        skipped.cancel()
        runCurrent()

        assertThat(holder.currentAlbumArtColorSchemePair.value).isSameInstanceAs(shown)
    }

    private fun uri(value: String): Uri = mockk { every { this@mockk.toString() } returns value }
}
