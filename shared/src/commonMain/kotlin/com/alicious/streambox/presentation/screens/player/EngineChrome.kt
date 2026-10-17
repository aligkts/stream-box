package com.alicious.streambox.presentation.screens.player

/** Player chrome that depends on which engine draws the picture. */
data class EngineChrome(val showPip: Boolean, val showAirPlay: Boolean, val notice: String?)

const val COMPATIBILITY_NOTICE = "Compatibility mode · AirPlay sends audio only; Picture in Picture is off"

/**
 * The compatibility engine draws into its own view, so system PiP cannot take it and AirPlay
 * only carries its audio. A phone acting as a car remote has no picture to send anywhere.
 */
fun engineChrome(usingCompatibility: Boolean, pipSupportedBySystem: Boolean, remote: Boolean): EngineChrome =
    EngineChrome(
        showPip = !usingCompatibility && pipSupportedBySystem && !remote,
        showAirPlay = !usingCompatibility && !remote,
        notice = if (usingCompatibility) COMPATIBILITY_NOTICE else null,
    )
