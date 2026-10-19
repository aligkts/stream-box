package com.alicious.streambox.player

import com.alicious.streambox.fakes.FakeStreamPlayer
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class SwitchingStreamPlayerTest {
    @Test fun manualSwitchReleasesNativeAndPreservesUrlUserAgentAndMute() = runTest {
        val native = FakeStreamPlayer()
        val compat = FakeStreamPlayer()
        val wrapper = SwitchingStreamPlayer({ native }, { compat }, CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler)))
        wrapper.setMedia("https://media.test/a", "Test-UA")
        wrapper.setMuted(true)
        assertTrue(wrapper.useCompatibilityEngine())
        assertTrue(native.released)
        assertTrue(wrapper.usingCompatibilityEngine)
        assertEquals(listOf<Pair<String, String?>>("https://media.test/a" to "Test-UA"), compat.mediaCalls)
        assertTrue(compat.isMuted())
        compat.play()
        assertEquals(PlaybackState.Playing, wrapper.state.value)
        native.mutableState.value = PlaybackState.Error("old callback")
        assertEquals(PlaybackState.Playing, wrapper.state.value)
        assertTrue(wrapper.useCompatibilityEngine())
        assertEquals(1, compat.mediaCalls.size)
    }
    @Test fun pauseSurvivesSwitchAndNewMediaReturnsToFreshNative() = runTest {
        val natives = mutableListOf<FakeStreamPlayer>()
        val compat = FakeStreamPlayer()
        val wrapper = SwitchingStreamPlayer({ FakeStreamPlayer().also { natives += it } }, { compat }, CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler)))
        wrapper.setMedia("https://media.test/a", null)
        wrapper.pause()
        wrapper.useCompatibilityEngine()
        assertEquals(PlaybackState.Paused, compat.state.value)
        wrapper.setMedia("https://media.test/b", null)
        assertTrue(compat.released)
        assertFalse(wrapper.usingCompatibilityEngine)
        assertEquals(2, natives.size)
        assertEquals("https://media.test/b", natives.last().mediaCalls.single().first)
    }
    @Test fun noFactoryOrNoMediaDoesNotSwitch() = runTest {
        val native = FakeStreamPlayer()
        val wrapper = SwitchingStreamPlayer({ native }, null, backgroundScope)
        assertFalse(wrapper.compatibilityEngineAvailable)
        assertFalse(wrapper.useCompatibilityEngine())
        wrapper.setMedia("https://media.test/a", null)
        assertFalse(wrapper.useCompatibilityEngine())
        assertFalse(native.released)
    }
    @Test fun nativeReturnPreservesPausedIntentAndReleaseClearsBoth() = runTest {
        val natives = mutableListOf<FakeStreamPlayer>()
        val compat = FakeStreamPlayer()
        val wrapper = SwitchingStreamPlayer({ FakeStreamPlayer().also { natives += it } }, { compat }, CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler)))
        wrapper.setMedia("https://media.test/a", null)
        wrapper.useCompatibilityEngine()
        wrapper.pause()
        wrapper.useNativeEngine()
        assertTrue(compat.released)
        assertEquals(PlaybackState.Paused, wrapper.state.value)
        wrapper.release()
        assertTrue(natives.last().released)
        assertEquals(PlaybackState.Idle, wrapper.state.value)
        assertFalse(wrapper.useCompatibilityEngine())
    }
    private class DelayedStop : StreamPlayer by FakeStreamPlayer() {
        val backend = FakeStreamPlayer()
        override val state get() = backend.state
        override fun setMedia(url: String, userAgent: String?) = backend.setMedia(url, userAgent)
        var completion: (() -> Unit)? = null
        override fun releaseWhenStopped(onStopped: () -> Unit) { completion = onStopped }
        fun finishStop() { backend.release(); completion?.invoke(); completion = null }
        val selections = mutableListOf<String?>()
        override fun selectSubtitle(id: String?) { selections += id }
    }

    @Test fun nativeWaitsForCompatibilityStopAndNewestRequestWins() = runTest {
        val natives = mutableListOf<FakeStreamPlayer>()
        val compat = DelayedStop()
        val wrapper = SwitchingStreamPlayer({ FakeStreamPlayer().also { natives += it } }, { compat }, CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler)))
        wrapper.setMedia("https://media.test/a", null)
        wrapper.useCompatibilityEngine()
        wrapper.useNativeEngine()
        assertEquals(0, natives.last().mediaCalls.size)
        wrapper.setMedia("https://media.test/newest", null)
        assertEquals(0, natives.last().mediaCalls.size)
        compat.finishStop()
        assertEquals("https://media.test/newest", natives.last().mediaCalls.single().first)
        assertFalse(wrapper.usingCompatibilityEngine)
    }

    @Test fun releaseDuringHandoffNeverStartsPendingMedia() = runTest {
        val natives = mutableListOf<FakeStreamPlayer>()
        val compat = DelayedStop()
        val wrapper = SwitchingStreamPlayer({ FakeStreamPlayer().also { natives += it } }, { compat }, CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler)))
        wrapper.setMedia("https://media.test/a", null)
        wrapper.useCompatibilityEngine()
        wrapper.useNativeEngine()
        var released = false
        wrapper.releaseWhenStopped { released = true }
        assertFalse(released)
        compat.finishStop()
        assertTrue(released)
        assertEquals(0, natives.last().mediaCalls.size)
        assertEquals(PlaybackState.Idle, wrapper.state.value)
    }

    @Test fun forwardsPictureInPictureAndExternalRouteOfTheRenderingEngine() = runTest {
        val native = FakeStreamPlayer()
        val wrapper = SwitchingStreamPlayer({ native }, { FakeStreamPlayer() }, CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler)))
        assertFalse(wrapper.pictureInPictureActive)
        native.pictureInPictureActive = true
        assertTrue(wrapper.pictureInPictureActive)
        native.externalVideoRouteActive = true
        assertTrue(wrapper.externalVideoRouteActive)
    }

    @Test fun subtitleTracksFollowTheActiveBackend() = runTest {
        val native = FakeStreamPlayer()
        val compat = FakeStreamPlayer()
        val wrapper = SwitchingStreamPlayer({ native }, { compat }, CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler)))
        wrapper.setMedia("https://media.test/a", null)
        val n = SubtitleTrack("av:0", "English", "en")
        native.subtitleTracksFlow.value = listOf(n)
        native.selectedSubtitleFlow.value = "av:0"
        assertEquals(listOf(n), wrapper.subtitleTracks.value)
        assertEquals("av:0", wrapper.selectedSubtitleId.value)
        wrapper.useCompatibilityEngine()
        assertEquals(emptyList(), wrapper.subtitleTracks.value)
        assertNull(wrapper.selectedSubtitleId.value)
        native.subtitleTracksFlow.value = listOf(n, n.copy(id = "av:1"))
        assertEquals(emptyList(), wrapper.subtitleTracks.value) // the old engine is no longer observed
        val c = SubtitleTrack("c", "English", "en")
        compat.subtitleTracksFlow.value = listOf(c)
        compat.selectedSubtitleFlow.value = "c"
        assertEquals(listOf(c), wrapper.subtitleTracks.value)
        assertEquals("c", wrapper.selectedSubtitleId.value)
        wrapper.release()
        assertEquals(emptyList(), wrapper.subtitleTracks.value)
        assertNull(wrapper.selectedSubtitleId.value)
    }

    @Test fun selectSubtitleGoesToActiveBackendOnlyAndIsDroppedWhileStopping() = runTest {
        val native = DelayedStop()
        val compat = FakeStreamPlayer()
        val wrapper = SwitchingStreamPlayer({ native }, { compat }, CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler)))
        wrapper.setMedia("https://media.test/a", null)
        wrapper.useCompatibilityEngine()
        wrapper.selectSubtitle("x") // native is stopping: dropped
        native.finishStop()
        wrapper.selectSubtitle("c")
        assertEquals(listOf<String?>("c"), compat.subtitleSelections)
        assertTrue(native.selections.isEmpty())
        wrapper.release()
        wrapper.selectSubtitle(null)
        assertEquals(listOf<String?>("c"), compat.subtitleSelections)
    }
}
