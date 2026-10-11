package com.alicious.streambox.platform

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Debug-only hook that lets the Settings screen start the platform cast receiver on the phone.
 * The iOS app assigns [start] and [stop] in debug builds only; when they are null the row is hidden.
 */
object CastReceiverControl {
    var start: (() -> Unit)? = null
    var stop: (() -> Unit)? = null

    private val _status = MutableStateFlow("stopped")
    val status: StateFlow<String> = _status.asStateFlow()

    fun reportStatus(text: String) {
        _status.value = text
    }
}
