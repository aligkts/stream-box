package com.alicious.streambox.platform

import com.alicious.streambox.domain.carsetup.LocationStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What the car setup screen needs from the platform. */
interface CarSetupPlatform {
    val isSupported: Boolean
    val locationStatus: StateFlow<LocationStatus>
    fun requestLocation()
    fun openAppSettings()
    fun askLocalNetwork()
}

/**
 * iOS installs these hooks at launch (before any Compose UI exists), like [CastReceiverControl].
 * Without hooks (Android) the car setup screen is never offered.
 */
object CarSetupControl : CarSetupPlatform {
    var requestLocationHook: (() -> Unit)? = null
    var openAppSettingsHook: (() -> Unit)? = null
    var askLocalNetworkHook: (() -> Unit)? = null

    override val isSupported: Boolean get() = requestLocationHook != null

    private val _locationStatus = MutableStateFlow(LocationStatus.NOT_DETERMINED)
    override val locationStatus: StateFlow<LocationStatus> = _locationStatus.asStateFlow()

    fun reportLocationStatus(status: LocationStatus) {
        _locationStatus.value = status
    }

    override fun requestLocation() { requestLocationHook?.invoke() }
    override fun openAppSettings() { openAppSettingsHook?.invoke() }
    override fun askLocalNetwork() { askLocalNetworkHook?.invoke() }
}
