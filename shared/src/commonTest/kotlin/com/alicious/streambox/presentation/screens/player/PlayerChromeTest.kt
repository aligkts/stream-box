package com.alicious.streambox.presentation.screens.player

import com.alicious.streambox.player.PlaybackState
import kotlin.test.Test
import kotlin.test.assertEquals

class PlayerChromeTest {

    @Test
    fun error_keepsTopBarSoTheUserCanLeave_evenWhenControlsAreHidden() {
        assertEquals(
            PlayerChrome(topBar = true, transport = false),
            playerChrome(controlsVisible = false, playback = PlaybackState.Error("x")),
        )
    }

    @Test
    fun error_hidesTransportControls() {
        assertEquals(
            PlayerChrome(topBar = true, transport = false),
            playerChrome(controlsVisible = true, playback = PlaybackState.Error(null)),
        )
    }

    @Test
    fun playing_showsEverythingWhileControlsAreVisible() {
        assertEquals(
            PlayerChrome(topBar = true, transport = true),
            playerChrome(controlsVisible = true, playback = PlaybackState.Playing),
        )
    }

    @Test
    fun playing_hidesEverythingWhenControlsAreHidden() {
        assertEquals(
            PlayerChrome(topBar = false, transport = false),
            playerChrome(controlsVisible = false, playback = PlaybackState.Playing),
        )
    }
}
