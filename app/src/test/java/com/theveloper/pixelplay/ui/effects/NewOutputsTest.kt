package com.theveloper.pixelplay.ui.effects

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class NewOutputsTest {
    @Test
    fun `what was connected before does not count`() {
        assertThat(NewOutputs(setOf("Buds")).update(setOf("Buds"))).isFalse()
    }

    @Test
    fun `a device counts once and again after it was gone`() {
        val outputs = NewOutputs(emptySet())
        assertThat(outputs.update(setOf("Buds"))).isTrue()
        // Its second and third output, for calls and for LE audio.
        assertThat(outputs.update(setOf("Buds"))).isFalse()
        assertThat(outputs.update(emptySet())).isFalse()
        assertThat(outputs.update(setOf("Buds"))).isTrue()
    }

    @Test
    fun `a second device counts`() {
        assertThat(NewOutputs(setOf("Car")).update(setOf("Car", "Buds"))).isTrue()
    }
}
