package com.theveloper.pixelplay.presentation.components.scoped

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.MutatorMutex
import androidx.compose.runtime.BroadcastFrameClock
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

class SheetMotionControllerTest {
    private val clock = BroadcastFrameClock()
    private val y = Animatable(0f)
    private val fraction = Animatable(1f)
    private val controller = SheetMotionController(y, fraction, MutatorMutex(), tween(300))
    private var now = 0L

    private fun frames(count: Int) = repeat(count) {
        now += 16_000_000
        clock.sendFrame(now)
    }

    /** The sheet is closing towards 1500 when the bottom bar moves its place to 1700. */
    private fun whileClosing(change: suspend () -> Unit) = runTest(UnconfinedTestDispatcher()) {
        halfClosed()
        backgroundScope.launch(clock) { change() }
        frames(60)
    }

    private fun TestScope.halfClosed() {
        backgroundScope.launch(clock) { controller.animateTo(targetExpanded = false, canExpand = true, collapsedY = 1_500f) }
        frames(8)
        assertThat(fraction.value).isGreaterThan(0.05f)
        assertThat(fraction.value).isLessThan(0.95f)
    }

    @Test
    fun `only placing the sheet anew leaves it half open`() {
        whileClosing { controller.syncToExpansion(1_700f) }
        assertThat(fraction.value).isGreaterThan(0.05f)
    }

    @Test
    fun `a closing sheet closes all the way when its place changes`() {
        whileClosing { controller.followCollapsedY(isDragging = false, targetExpanded = false, canExpand = true, collapsedY = 1_700f) }
        assertThat(fraction.value).isEqualTo(0f)
        assertThat(y.value).isEqualTo(1_700f)
    }

    @Test
    fun `a finger on the sheet keeps it`() = runTest(UnconfinedTestDispatcher()) {
        controller.snapTo(750f, 0.5f)
        backgroundScope.launch(clock) { controller.followCollapsedY(isDragging = true, targetExpanded = false, canExpand = true, collapsedY = 1_700f) }
        frames(60)
        assertThat(fraction.value).isEqualTo(0.5f)
        assertThat(y.value).isEqualTo(850f)
    }
}
