package com.alicious.streambox.platform

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Lets the phone Cast screen run the platform cast receiver. The iOS app assigns [start] and
 * [stop]; Android has no receiver, leaves them null, and the Cast tab is not shown.
 *
 * [status] is the receiver's raw status: "stopped", "waiting", "receiving", "receiving:<title>",
 * "quotaExceeded" or "failed: <reason>".
 */
object CastReceiverControl {
    var start: (() -> Unit)? = null
    var stop: (() -> Unit)? = null

    val isSupported: Boolean get() = start != null

    private val _status = MutableStateFlow("stopped")
    val status: StateFlow<String> = _status.asStateFlow()

    fun reportStatus(text: String) {
        _status.value = text
    }
}
