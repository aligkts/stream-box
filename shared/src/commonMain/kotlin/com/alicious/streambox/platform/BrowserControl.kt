package com.alicious.streambox.platform

/** iOS installs this before Compose starts; the callback opens the already-started session player. */
object BrowserControl {
    var open: ((onPlaying: (Boolean) -> Unit) -> Unit)? = null
    val isSupported: Boolean get() = open != null
}
