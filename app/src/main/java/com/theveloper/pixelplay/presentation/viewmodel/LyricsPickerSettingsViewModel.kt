package com.theveloper.pixelplay.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.theveloper.pixelplay.data.preferences.UserPreferencesRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Owns the "Always open the picker instead of auto-applying the first match"
 * switch shown in the lyrics search dialog.
 *
 * The choice is a global user preference: it applies to every song and is
 * written straight to DataStore, so it survives closing the dialog as well as
 * app restarts.
 */
@HiltViewModel
class LyricsPickerSettingsViewModel @Inject constructor(
    private val userPreferencesRepository: UserPreferencesRepository,
) : ViewModel() {

    private val _forcePickResults = MutableStateFlow(false)
    val forcePickResults: StateFlow<Boolean> = _forcePickResults.asStateFlow()

    /** True once the user changed the switch in this process; avoids a late
     *  initial read overwriting a fresh choice. */
    private var changedByUser = false

    init {
        viewModelScope.launch {
            val stored = userPreferencesRepository.lyricsForcePickResultsFlow.first()
            if (!changedByUser) _forcePickResults.value = stored
        }
    }

    fun setForcePickResults(enabled: Boolean) {
        changedByUser = true
        _forcePickResults.value = enabled
        viewModelScope.launch {
            userPreferencesRepository.setLyricsForcePickResults(enabled)
        }
    }
}
