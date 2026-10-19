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

    @Test fun subtitleTracksSkipDisabledEntryAndUseLanguageLabels() {
        val relay = IosCompatibilityPlayer(UIView()); relay.command = { _, _, _, _ -> }
        relay.setMedia("file:///v.mov", null)
        relay.reportSubtitleTracks(listOf(-1, 3, 4), listOf("Disable", "Track 1 - [English]", "Track 2 - [Turkish]"), 3)
        assertEquals(listOf(SubtitleTrack("vlc:3", "English", "en"), SubtitleTrack("vlc:4", "Turkish", "tr")), relay.subtitleTracks.value)
        assertEquals("vlc:3", relay.selectedSubtitleId.value)
    }
    @Test fun selectSubtitleSendsVlcIdAndOffSendsMinusOne() {
        val relay = IosCompatibilityPlayer(UIView())
        val sent = mutableListOf<Long>()
        relay.command = { action, _, _, value -> if (action == "subtitle") sent += value }
        relay.setMedia("file:///v.mov", null)
        relay.reportSubtitleTracks(listOf(-1, 3, 4), listOf("Disable", "Track 1 - [English]", "Track 2 - [Turkish]"), -1)
        relay.selectSubtitle("vlc:4")
        relay.selectSubtitle(null)
        assertEquals(listOf(4L, -1L), sent)
    }
    @Test fun unknownSubtitleIdIsIgnored() {
        val relay = IosCompatibilityPlayer(UIView())
        val sent = mutableListOf<Long>()
        relay.command = { action, _, _, value -> if (action == "subtitle") sent += value }
        relay.setMedia("file:///v.mov", null)
        relay.reportSubtitleTracks(listOf(-1, 3), listOf("Disable", "Track 1 - [English]"), -1)
        relay.selectSubtitle("av:0")
        relay.selectSubtitle("vlc:9")
        assertEquals(emptyList(), sent)
    }
    @Test fun newMediaClearsSubtitleTracks() {
        val relay = IosCompatibilityPlayer(UIView()); relay.command = { _, _, _, _ -> }
        relay.setMedia("file:///v.mov", null)
        relay.reportSubtitleTracks(listOf(-1, 3), listOf("Disable", "Track 1 - [English]"), 3)
        relay.setMedia("file:///w.mov", null)
        assertEquals(emptyList(), relay.subtitleTracks.value)
        assertNull(relay.selectedSubtitleId.value)
    }
    @Test fun selectedMinusOneMeansOff() {
        val relay = IosCompatibilityPlayer(UIView()); relay.command = { _, _, _, _ -> }
        relay.setMedia("file:///v.mov", null)
        relay.reportSubtitleTracks(listOf(-1, 3), listOf("Disable", "Track 1 - [English]"), -1)
        assertEquals(listOf(SubtitleTrack("vlc:3", "English", "en")), relay.subtitleTracks.value)
        assertNull(relay.selectedSubtitleId.value)
    }
    @Test fun duplicateVlcNamesGetUniqueLabelsAndReleaseClears() {
        val relay = IosCompatibilityPlayer(UIView()); relay.command = { _, _, _, _ -> }
        relay.setMedia("file:///v.mov", null)
        relay.reportSubtitleTracks(listOf(-1, 3, 4), listOf("Disable", "Track 1 - [English]", "Track 2 - [English]"), 4)
        assertEquals(listOf("English", "English (2)"), relay.subtitleTracks.value.map { it.label })
        relay.release()
        relay.reportStopped()
        assertEquals(emptyList(), relay.subtitleTracks.value)
        assertNull(relay.selectedSubtitleId.value)
    }
}
