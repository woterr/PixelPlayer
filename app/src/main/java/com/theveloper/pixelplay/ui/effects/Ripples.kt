package com.theveloper.pixelplay.ui.effects

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.theveloper.pixelplay.data.preferences.DesignEffect
import com.theveloper.pixelplay.ui.theme.AppDesign
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.collectLatest

/** Moments worth a ripple over the whole app. Nobody sees one while the app is closed, so none are kept. */
object Ripples {
    private val _events = MutableSharedFlow<Offset>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val events = _events.asSharedFlow()

    /** [origin] is a fraction of the screen. */
    fun start(origin: Offset = Offset(0.5f, 0.25f)) {
        _events.tryEmit(origin)
    }
}

/** Put on the root of the app: shows the [Ripples] that happen while it is on screen. */
@Composable
fun Modifier.ripples(): Modifier {
    val seconds = remember { Animatable(0f) }
    var origin by remember { mutableStateOf(Offset(0.5f, 0.25f)) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            Ripples.events.collectLatest {
                if (!AppDesign.has(DesignEffect.RIPPLE)) return@collectLatest
                origin = it
                try {
                    seconds.snapTo(0f)
                    seconds.animateTo(LIQUID_RIPPLE_SECONDS, tween((LIQUID_RIPPLE_SECONDS * 1000).toInt(), easing = LinearEasing))
                } finally {
                    // Also when the app is left halfway: a still wave must not stay on the screen.
                    kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { seconds.snapTo(0f) }
                }
            }
        }
    }
    return liquidRipple(seconds = { seconds.value }, origin = { origin }, ringColor = MaterialTheme.colorScheme.primary)
}

/**
 * Tells which headphones and speakers are new. One Bluetooth device shows up as several
 * outputs, one after the other, so they count by name.
 */
internal class NewOutputs(private var known: Set<String>) {
    fun update(now: Set<String>): Boolean = (now - known).isNotEmpty().also { known = now }
}

/** Emits when headphones, a speaker or a car connects while this is collected. */
fun connectedOutputs(context: Context): Flow<Unit> = callbackFlow {
    val audio = context.getSystemService(AudioManager::class.java)
    fun names(): Set<String> = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        .filter { it.type in PERSONAL_OUTPUTS }
        .mapTo(mutableSetOf()) { it.productName?.toString().orEmpty() }

    // Android reports everything already connected as added right after registering.
    val outputs = NewOutputs(names())
    val callback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<AudioDeviceInfo>) {
            if (outputs.update(names())) trySend(Unit)
        }

        override fun onAudioDevicesRemoved(removed: Array<AudioDeviceInfo>) {
            outputs.update(names())
        }
    }
    audio.registerAudioDeviceCallback(callback, null)
    awaitClose { audio.unregisterAudioDeviceCallback(callback) }
}

private val PERSONAL_OUTPUTS = setOf(
    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
    AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
    AudioDeviceInfo.TYPE_BLE_HEADSET,
    AudioDeviceInfo.TYPE_BLE_SPEAKER,
    AudioDeviceInfo.TYPE_HEARING_AID,
    AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
    AudioDeviceInfo.TYPE_WIRED_HEADSET,
    AudioDeviceInfo.TYPE_USB_HEADSET,
)
