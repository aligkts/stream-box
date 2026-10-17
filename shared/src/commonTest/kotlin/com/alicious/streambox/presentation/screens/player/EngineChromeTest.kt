package com.alicious.streambox.presentation.screens.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class EngineChromeTest {
    @Test
    fun compatibilityChromeHidesPipAndAirPlay() {
        assertEquals(
            EngineChrome(
                showPip = false,
                showAirPlay = false,
                notice = "Compatibility mode · AirPlay sends audio only; Picture in Picture is off",
            ),
            engineChrome(true, true, false),
        )
    }

    @Test
    fun nativeChromeKeepsPlatformCapabilities() {
        assertEquals(EngineChrome(true, true, null), engineChrome(false, true, false))
        assertFalse(engineChrome(false, false, false).showPip)
    }

    @Test
    fun remoteHidesAirPlayRegardlessOfEngine() {
        assertFalse(engineChrome(false, true, true).showAirPlay)
    }
}
