package com.digino.twinwallpaperchanger.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.digino.twinwallpaperchanger.data.prefs.AppSettings
import com.digino.twinwallpaperchanger.data.prefs.SettingsRepository
import com.digino.twinwallpaperchanger.domain.model.GestureAction
import com.digino.twinwallpaperchanger.domain.model.Interval
import com.digino.twinwallpaperchanger.domain.model.Screen
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(private val repository: SettingsRepository) : ViewModel() {

    /** 불러오기 전에는 null. */
    val settings: StateFlow<AppSettings?> = repository.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setInterval(screen: Screen, interval: Interval) {
        viewModelScope.launch { repository.setInterval(screen, interval) }
    }

    fun setGestureAction(tapCount: Int, action: GestureAction) {
        viewModelScope.launch { repository.setGestureAction(tapCount, action) }
    }

    fun setAdvanceOnHomeVisible(enabled: Boolean) {
        viewModelScope.launch { repository.setAdvanceOnHomeVisible(enabled) }
    }

    fun setAdvanceOnUnlock(enabled: Boolean) {
        viewModelScope.launch { repository.setAdvanceOnUnlock(enabled) }
    }

    fun setPauseWhileScreenOff(enabled: Boolean) {
        viewModelScope.launch { repository.setPauseWhileScreenOff(enabled) }
    }
}
