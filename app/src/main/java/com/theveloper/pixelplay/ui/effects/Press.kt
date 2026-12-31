package com.theveloper.pixelplay.ui.effects

import androidx.compose.runtime.State
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChangedIgnoreConsumed
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import com.theveloper.pixelplay.data.preferences.DesignEffect
import com.theveloper.pixelplay.ui.theme.AppDesign
import kotlinx.coroutines.delay

/** Reports touches without taking them from whatever handles the click. */
private fun Modifier.onPressed(key: Any?, onChange: (Boolean) -> Unit): Modifier = pointerInput(key) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        onChange(true)
        try {
            // The click under this takes the touch for itself, which is fine. Taking its movement means a scroll.
            while (true) {
                val change = awaitPointerEvent(PointerEventPass.Final).changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed || (change.isConsumed && change.positionChangedIgnoreConsumed())) break
            }
        } finally {
            onChange(false)
        }
    }
}

/** A long press on something that already has a click. The click does not follow it. */
@Composable
fun Modifier.onLongPress(label: String, action: () -> Unit): Modifier {
    val current by rememberUpdatedState(action)
    val feedback = LocalHapticFeedback.current
    return semantics { onLongClick(label) { current(); true } }.pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val endedEarly = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                while (true) {
                    val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed || (change.position - down.position).getDistance() > viewConfiguration.touchSlop) break
                }
                true
            }
            if (endedEarly != null) return@awaitEachGesture
            feedback.performHapticFeedback(HapticFeedbackType.LongPress)
            current()
            // Taken from the button, or it would count as a click when the finger lifts.
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                event.changes.forEach { it.consume() }
            } while (event.changes.any { it.pressed })
        }
    }
}

/** Sinks a little under the finger and springs back. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun Modifier.pressBounce(depth: Float = 0.04f): Modifier {
    if (!AppDesign.has(DesignEffect.PRESS_BOUNCE)) return this
    val scale = remember { Animatable(1f) }
    var pressed by remember { mutableStateOf(false) }
    val spec = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
    LaunchedEffect(pressed) {
        val target = if (pressed) 1f - depth else 1f
        if (scale.value != target) scale.animateTo(target, spec)
    }
    return onPressed(Unit) { pressed = it }.graphicsLayer {
        scaleX = scale.value
        scaleY = scale.value
    }
}

/** Buttons in a row that share its width: the pressed one grows and its neighbours give way. */
class ButtonSqueeze internal constructor(private val weights: List<State<Float>>, private val onPress: (Int, Boolean) -> Unit) {
    // A bouncy spring may overshoot, and a row weight must stay above zero.
    fun weight(index: Int): Float = weights[index].value.coerceAtLeast(0.1f)

    fun touch(index: Int): Modifier = Modifier.onPressed(index) { onPress(index, it) }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun rememberButtonSqueeze(count: Int): ButtonSqueeze {
    var touched by remember { mutableStateOf<Int?>(null) }
    var grown by remember { mutableStateOf<Int?>(null) }
    val on = AppDesign.has(DesignEffect.BUTTON_GROUPS)
    LaunchedEffect(touched) {
        // A quick tap would otherwise end before anything has moved.
        if (touched == null) delay(120)
        grown = touched
    }
    val spec = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
    val weights = List(count) { index ->
        animateFloatAsState(
            targetValue = when {
                !on || grown == null -> 1f
                grown == index -> 1.3f
                else -> 0.88f
            },
            animationSpec = spec,
            label = "squeeze",
        )
    }
    return ButtonSqueeze(weights) { index, pressed ->
        if (pressed) touched = index else if (touched == index) touched = null
    }
}
