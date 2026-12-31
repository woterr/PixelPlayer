package com.theveloper.pixelplay.glance

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class GlanceFrameDelayTest {
    @Test
    fun `a still cover asks for almost no frames`() {
        assertThat(glanceFrameDelay(settling = false, turning = false)).isAtLeast(5_000L)
    }

    @Test
    fun `a song change is smooth even when the cover is still`() {
        assertThat(glanceFrameDelay(settling = true, turning = false)).isEqualTo(16L)
    }
}
