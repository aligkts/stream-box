package com.alicious.streambox.domain.carsetup

import com.alicious.streambox.dlna.DlnaKeys
import com.alicious.streambox.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The two car setup flags. [shown] is null until [load] has read them. */
class CarSetupStore(private val settings: SettingsRepository) {
    private val _shown = MutableStateFlow<Boolean?>(null)
    val shown: StateFlow<Boolean?> = _shown.asStateFlow()

    private val _localNetworkAsked = MutableStateFlow(false)
    val localNetworkAsked: StateFlow<Boolean> = _localNetworkAsked.asStateFlow()

    suspend fun load() {
        var asked = settings.getValue(KEY_LOCAL_NETWORK_ASKED) == TRUE
        // Existing installs: the receiver writes its device id the first time it runs, which is when iOS asked.
        if (!asked && settings.getValue(DlnaKeys.UDN) != null) {
            settings.setValue(KEY_LOCAL_NETWORK_ASKED, TRUE)
            asked = true
        }
        if (asked) _localNetworkAsked.value = true
        _shown.value = _shown.value == true || settings.getValue(KEY_SHOWN) == TRUE
    }

    /**
     * In memory only: called as the main screen opens the screen by itself, so the main screen does not
     * open it again while the first one is still animating out. [markShown] persists it on dismissal.
     */
    fun consumeAutoShow() {
        _shown.value = true
    }

    suspend fun markShown() {
        _shown.value = true
        settings.setValue(KEY_SHOWN, TRUE)
    }

    suspend fun markLocalNetworkAsked() {
        _localNetworkAsked.value = true
        settings.setValue(KEY_LOCAL_NETWORK_ASKED, TRUE)
    }

    companion object {
        const val KEY_SHOWN = "car_setup_shown"
        const val KEY_LOCAL_NETWORK_ASKED = "local_network_asked"
        private const val TRUE = "true"
    }
}
