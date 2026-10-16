package com.alicious.streambox.platform

/**
 * Opens the camera to read a QR code. The iOS app assigns [scan]; it calls back on the main thread
 * with the code's text, or never when the user cancels. Android leaves it null and hides the button.
 */
object QrCodeScanner {
    var scan: ((onResult: (String) -> Unit) -> Unit)? = null

    val isSupported: Boolean get() = scan != null
}
