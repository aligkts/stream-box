package com.alicious.streambox.player

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class NativePauseTest {
    @Test fun pauseDuringAssetLoadingIsNotOverwrittenByPolling() = runTest {
        val player = IosStreamPlayer(backgroundScope)
        try {
            player.setMedia("https://example.invalid/owned.m3u8", null)
            player.pause()
            runCurrent()
            assertEquals(PlaybackState.Paused, player.state.value)
        } finally { player.release() }
    }

    @Test fun resumeOfAnUnreadyAssetReportsBufferingRatherThanPlaying() = runTest {
        val player = IosStreamPlayer(backgroundScope)
        try {
            player.setMedia("https://example.invalid/owned.m3u8", null)
            player.pause()
            player.play()
            assertEquals(PlaybackState.Buffering, player.state.value)
        } finally { player.release() }
    }
}
