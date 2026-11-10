package com.alicious.streambox.presentation.screens.main

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.alicious.streambox.analytics.Analytics
import com.alicious.streambox.analytics.AnalyticsEvents
import com.alicious.streambox.domain.carsetup.CarSetupStore
import com.alicious.streambox.domain.carsetup.carSetupAutoShow
import com.alicious.streambox.domain.playlist.StartupPlaylistRefresh
import com.alicious.streambox.domain.playlist.ChannelHealthMonitor
import com.alicious.streambox.domain.repository.SettingsRepository
import com.alicious.streambox.platform.CarSetupPlatform
import com.alicious.streambox.player.PipSession
import com.alicious.streambox.presentation.components.MainTab
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class MainViewModel(
    private val settingsRepository: SettingsRepository,
    private val analytics: Analytics,
    healthMonitor: ChannelHealthMonitor,
    startupRefresh: StartupPlaylistRefresh,
    private val carSetupStore: CarSetupStore,
    carSetupPlatform: CarSetupPlatform,
    playbackIdle: Flow<Boolean>,
) : ViewModel() {

    val onboardingCompleted: StateFlow<Boolean?> = settingsRepository
        .observeOnboardingCompleted()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** The main screen opens the car setup screen once when this turns true (iOS only). */
    val showCarSetup: StateFlow<Boolean> = carSetupAutoShow(
        platform = carSetupPlatform,
        store = carSetupStore,
        onboardingCompleted = settingsRepository.observeOnboardingCompleted(),
        playbackIdle = playbackIdle,
    ).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    private val _tab = MutableStateFlow(MainTab.Home)
    val tab: StateFlow<MainTab> = _tab.asStateFlow()

    init {
        healthMonitor.requestCheck()
        viewModelScope.launch { startupRefresh.runOnce() }
        viewModelScope.launch {
            PipSession.autoEnabled = settingsRepository.getAutoPip()
        }
    }
    /** Call just before navigating to the car setup screen because [showCarSetup] turned true. */
    fun onCarSetupAutoOpened() = carSetupStore.consumeAutoShow()

    fun selectTab(tab: MainTab) {
        _tab.value = tab
    }

    fun completeOnboarding() {
        viewModelScope.launch {
            settingsRepository.setOnboardingCompleted(true)
            analytics.track(AnalyticsEvents.ONBOARDING_COMPLETED)
        }
    }
}
