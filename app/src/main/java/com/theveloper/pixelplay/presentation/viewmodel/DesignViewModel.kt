package com.theveloper.pixelplay.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.theveloper.pixelplay.data.preferences.DesignEffect
import com.theveloper.pixelplay.data.preferences.DesignPreferences
import com.theveloper.pixelplay.data.preferences.DesignTheme
import com.theveloper.pixelplay.data.preferences.NewSettings
import com.theveloper.pixelplay.data.preferences.ThemePreset
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class DesignViewModel @Inject constructor(private val preferences: DesignPreferences) : ViewModel() {
    val presets: StateFlow<List<ThemePreset>> =
        preferences.presets.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Null until read, so that no dot flashes up on settings that were seen long ago. */
    val seen: StateFlow<Set<String>?> = preferences.seen.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun setTheme(theme: DesignTheme) = save { setTheme(theme) }
    fun setEffect(effect: DesignEffect, on: Boolean) = save { setEffect(effect, on) }
    fun setAllEffects(on: Boolean) = save { setAllEffects(on) }
    fun savePreset(name: String, theme: DesignTheme) = save { savePreset(ThemePreset(name, theme)) }
    fun removePreset(name: String) = save { removePreset(name) }
    fun markSeen(ids: Set<String>) = save { markSeen(ids) }

    // The last change is often made while leaving the screen, which ends this scope.
    private fun save(change: suspend DesignPreferences.() -> Unit) {
        viewModelScope.launch(NonCancellable) { preferences.change() }
    }
}

fun Set<String>?.hasNew(ids: Set<String>): Boolean = this != null && NewSettings.hasNew(ids, this)
fun Set<String>?.hasNew(id: String): Boolean = hasNew(setOf(id))
