package com.alicious.streambox.player

import platform.UIKit.UIView
import kotlin.test.*

class CompatibilityRelayTest {
    @Test fun muteIsReappliedWhenAudioReportsPlaying() {
        val relay = IosCompatibilityPlayer(UIView())
        val applied = mutableListOf<Long>()
        relay.command = { action, _, _, value -> if (action == "mute") applied += value }
        relay.setMedia("https://media.test/a", null)
        relay.setMuted(true)
        applied.clear()
        relay.reportState("playing")
        assertEquals(listOf(1L), applied)
    }
    @Test fun releaseCompletionWaitsForNativeStopAcknowledgment() {
        val relay = IosCompatibilityPlayer(UIView())
        relay.command = { _, _, _, _ -> }
        var stopped = false
        relay.releaseWhenStopped { stopped = true }
        assertFalse(stopped)
        relay.reportStopped()
        assertTrue(stopped)
        assertNull(relay.command)
    }
    @Test fun latePlayingNotificationReappliesPauseIntent() {
        val relay = IosCompatibilityPlayer(UIView())
        var pauses = 0
        relay.command = { action, _, _, _ -> if (action == "pause") pauses++ }
        relay.setMedia("https://media.test/a", null)
        relay.pause()
        relay.reportState("playing")
        assertEquals(com.alicious.streambox.player.PlaybackState.Paused, relay.state.value)
        assertEquals(2, pauses)
    }

    @Test fun timeoutRemainsAnErrorAfterLateCallbacksAndNativeStop() {
        val relay = IosCompatibilityPlayer(UIView())
        relay.command = { _, _, _, _ -> }
        relay.setMedia("https://media.test/a", null)
        relay.reportState("timeout")
        assertTrue(relay.state.value is PlaybackState.Error)
        relay.reportState("playing")
        relay.reportState("buffering")
        relay.reportStopped()
        assertTrue(relay.state.value is PlaybackState.Error)
        assertNull(relay.command)
        relay.pause()
        relay.play()
        assertTrue(relay.state.value is PlaybackState.Error, "Transport commands must not clear a terminal failure")
        var stopped = false
        relay.releaseWhenStopped { stopped = true }
        assertTrue(stopped)
    }
    @Test fun pausedIntentIsNotOverwrittenByBuffering() {
        val relay = IosCompatibilityPlayer(UIView())
        relay.setMedia("https://media.test/a", null)
        relay.pause()
        relay.reportState("buffering")
        assertEquals(PlaybackState.Paused, relay.state.value)
    }

}
