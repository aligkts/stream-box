package com.alicious.streambox.platform

/**
 * Opens the camera to read a QR code. A platform app assigns [scan]; it calls back on the main thread
 * with the code's text, or never when the user cancels.  A platform that leaves it null hides the button.
 */
object QrCodeScanner {
    var scan: ((onResult: (String) -> Unit) -> Unit)? = null

    val isSupported: Boolean get() = scan != null
}

/** Holds the pending field callback across Activity recreation; delivers trimmed, non-blank text at most once. */
class QrScanRelay {
    private var pending: ((String) -> Unit)? = null

    fun begin(onResult: (String) -> Unit) {
        pending = onResult
    }

    fun deliver(text: String?) {
        val callback = pending
        pending = null
        val trimmed = text?.trim()
        if (callback != null && !trimmed.isNullOrEmpty()) callback(trimmed)
    }
}
