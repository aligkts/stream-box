package com.alicious.streambox.player

/**
 * Platform Picture-in-Picture helpers.
 * Android: system PiP window. iOS: AVKit PiP when supported.
 */
expect fun isPictureInPictureSupported(): Boolean

expect fun enterPictureInPicture(): Boolean

/**
 * [active] — player screen is showing (candidate for auto-PiP).
 * [autoEnabled] — user preference from Settings (default true).
 */
object PipSession {
    var active: Boolean = false
    var autoEnabled: Boolean = true
}
