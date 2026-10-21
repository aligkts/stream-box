package com.alicious.streambox.presentation.components

import com.alicious.streambox.domain.model.Channel
import com.alicious.streambox.player.ExternalMedia
import com.alicious.streambox.player.PlaybackState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NowPlayingBarTest {
    private val channel = Channel(id = "c1", playlistId = "p", name = "TRT 1", streamUrl = "u", logoUrl = "l")

    @Test
    fun hiddenWhileIdle() {
        assertFalse(nowPlayingBar(channel, null, PlaybackState.Idle, onCar = true, hasNext = true).visible)
        assertFalse(nowPlayingBar(null, null, PlaybackState.Playing, onCar = true, hasNext = false).visible)
    }

    @Test
    fun showsChannel() {
        val bar = nowPlayingBar(channel, null, PlaybackState.Playing, onCar = true, hasNext = true)
        assertTrue(bar.visible && bar.playing && bar.onCar && bar.hasNext)
        assertEquals("c1", bar.channelId)
        assertEquals("TRT 1", bar.title)
    }

    @Test
    fun castHasNoChannelToOpen() {
        val bar = nowPlayingBar(null, ExternalMedia("Clip"), PlaybackState.Paused, onCar = false, hasNext = false)
        assertTrue(bar.visible)
        assertNull(bar.channelId)
        assertFalse(bar.playing)
        assertEquals("Clip", bar.title)
        assertFalse(bar.canOpenPlayer)
    }
    @Test fun importedVideoCanBeReopenedWithoutChannelQueue() {
        val bar = nowPlayingBar(null, ExternalMedia("Holiday", "v1"), PlaybackState.Paused, onCar = false, hasNext = false)
        assertTrue(bar.visible)
        assertEquals("v1", bar.localVideoId)
        assertNull(bar.channelId)
        assertEquals("Holiday", bar.title)
        assertFalse(bar.hasNext)
    }

    @Test fun serverItemShowsTitleAndCanBeReopened() {
        val bar = nowPlayingBar(null, ExternalMedia("Pilot", serverItemId = "e1"), PlaybackState.Playing, onCar = false, hasNext = true)
        assertTrue(bar.visible && bar.playing && bar.hasNext)
        assertEquals("e1", bar.serverItemId)
        assertNull(bar.localVideoId)
        assertNull(bar.channelId)
        assertEquals("Pilot", bar.title)
    }
    @Test fun browserVideoReopensItsRunningSession() {
        val bar = nowPlayingBar(null, ExternalMedia("Browser video", isBrowser = true), PlaybackState.Playing, onCar = false, hasNext = false)
        assertTrue(bar.canOpenPlayer)
        assertTrue(bar.isBrowser)
        assertNull(bar.serverItemId)
        assertNull(bar.localVideoId)
        assertNull(bar.channelId)
        assertFalse(bar.hasNext)
    }

}
