package com.alicious.streambox.platform

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Lets the phone Cast screen show and stop iPhone screen mirroring to the car. The iOS app
 * assigns [stop]; Android leaves it null and the mirroring section is not shown.
 *
 * [status] is the mirroring session's raw status: "unavailable", "idle", "waiting", "noPicture",
 * "mirroring", "blocked", "paused" or "failed". It never carries content.
 */
object ScreenMirrorControl {
    var stop: (() -> Unit)? = null

    val isSupported: Boolean get() = stop != null

    private val _status = MutableStateFlow("unavailable")
    val status: StateFlow<String> = _status.asStateFlow()

    fun reportStatus(text: String) {
        _status.value = text
    }
}
