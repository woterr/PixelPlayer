package com.theveloper.pixelplay.ui.theme

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import com.theveloper.pixelplay.data.preferences.Design
import com.theveloper.pixelplay.data.preferences.DesignEffect
import com.theveloper.pixelplay.data.preferences.DesignPreferences
import com.theveloper.pixelplay.data.preferences.DesignTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * The design in use. It is app-wide state because corner radii and the font are read in
 * hundreds of places, many of them outside composition. Only [start] writes it, and reading
 * it in a composable or a draw block follows later changes.
 */
object AppDesign {
    var design by mutableStateOf(Design())
        private set

    /** False until the stored design is known, so the first frame is not drawn in the wrong one. */
    var isLoaded by mutableStateOf(false)
        private set

    val theme: DesignTheme get() = design.theme

    fun has(effect: DesignEffect): Boolean = design.has(effect)

    fun start(context: Context, preferences: DesignPreferences, scope: CoroutineScope) {
        scope.launch(Dispatchers.Main) {
            combine(preferences.design, powerSave(context)) { design, saving -> design.copy(powerSave = saving) }
                .collect {
                    if (it.theme.fontAxes != design.theme.fontAxes) GoogleSansRounded = appFont(it.theme.fontAxes)
                    design = it
                    isLoaded = true
                }
        }
    }

    private fun powerSave(context: Context): Flow<Boolean> = callbackFlow {
        val power = context.getSystemService(PowerManager::class.java)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                trySend(power.isPowerSaveMode)
            }
        }
        ContextCompat.registerReceiver(
            context, receiver, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        trySend(power.isPowerSaveMode)
        awaitClose { context.unregisterReceiver(receiver) }
    }
}
