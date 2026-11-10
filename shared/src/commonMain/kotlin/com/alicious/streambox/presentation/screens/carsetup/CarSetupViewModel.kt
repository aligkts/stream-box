package com.alicious.streambox.presentation.screens.carsetup

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.alicious.streambox.analytics.Analytics
import com.alicious.streambox.analytics.AnalyticsEvents
import com.alicious.streambox.domain.carsetup.CarSetupPolicy
import com.alicious.streambox.domain.carsetup.CarSetupStore
import com.alicious.streambox.domain.carsetup.PermissionRow
import com.alicious.streambox.platform.CarSetupPlatform
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class CarSetupUi(val location: PermissionRow, val localNetwork: PermissionRow)

class CarSetupViewModel(
    private val store: CarSetupStore,
    private val platform: CarSetupPlatform,
    private val analytics: Analytics,
) : ViewModel() {

    val ui: StateFlow<CarSetupUi> = combine(platform.locationStatus, store.localNetworkAsked) { location, asked ->
        CarSetupUi(CarSetupPolicy.locationRow(location), CarSetupPolicy.localNetworkRow(asked))
    }.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        CarSetupUi(
            CarSetupPolicy.locationRow(platform.locationStatus.value),
            CarSetupPolicy.localNetworkRow(store.localNetworkAsked.value),
        ),
    )

    init {
        analytics.track(AnalyticsEvents.CAR_SETUP_SHOWN)
        // Opening counts as shown, so leaving by the back gesture (or the app closing) never shows it again.
        persist { store.markShown() }
    }

    fun allowLocation() = platform.requestLocation()

    fun openSettings() = platform.openAppSettings()

    fun allowLocalNetwork() {
        platform.askLocalNetwork()
        persist { store.markLocalNetworkAsked() }
    }

    fun dismiss() {
        analytics.track(AnalyticsEvents.CAR_SETUP_DONE)
        persist { store.markShown() }
    }

    /** The screen closes right after these calls; the write must finish even if the view model is cleared. */
    private fun persist(block: suspend () -> Unit) {
        viewModelScope.launch(NonCancellable) { block() }
    }
}
