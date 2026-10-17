package com.alicious.streambox.player

import com.alicious.streambox.domain.model.Channel
import com.alicious.streambox.fakes.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class CompatibilitySessionTest {
    @Test fun carConnectionRestoresNativeButAllowsManualCarSelection() = runTest {
        val scope = CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler))
        val wrapper = SwitchingStreamPlayer({ FakeStreamPlayer() }, { FakeStreamPlayer() }, scope)
        val session = PlaybackSession({ wrapper }, FakePlaylistRepository(channels = listOf(Channel("a", "p", name="A", streamUrl="https://media.test/a"))), FakeSettingsRepository(), RecordingAnalytics(), scope)
        session.play("a", listOf("a"), PlaybackSurface.PHONE)
        assertTrue(session.tryCompatibilityPlayback())
        assertTrue(wrapper.usingCompatibilityEngine)
        session.carConnected = true
        assertFalse(wrapper.usingCompatibilityEngine)
        assertTrue(session.tryCompatibilityPlayback())
        assertTrue(wrapper.usingCompatibilityEngine)
        session.carConnected = false
        assertFalse(wrapper.usingCompatibilityEngine)
    }
    @Test fun externalMediaCannotSelectCompatibility() = runTest {
        val scope = CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler))
        val wrapper = SwitchingStreamPlayer({ FakeStreamPlayer() }, { FakeStreamPlayer() }, scope)
        val session = PlaybackSession({ wrapper }, FakePlaylistRepository(), FakeSettingsRepository(), RecordingAnalytics(), scope)
        session.playExternal("Cast", "https://media.test/a")
        assertFalse(session.tryCompatibilityPlayback())
    }
    private class SlowRelease(val backend: FakeStreamPlayer = FakeStreamPlayer()) : StreamPlayer by backend {
        var completion: (() -> Unit)? = null
        override fun releaseWhenStopped(onStopped: () -> Unit) { completion = onStopped }
        fun finish() { backend.release(); completion?.invoke() }
    }

    @Test fun aNewSessionPlayWaitsForPreviousVlcStop() = runTest {
        val scope = CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler))
        val first = SlowRelease()
        val second = FakeStreamPlayer()
        var creations = 0
        val repo = FakePlaylistRepository(channels = listOf(
            Channel("a", "p", name="A", streamUrl="https://media.test/a"),
            Channel("b", "p", name="B", streamUrl="https://media.test/b"),
        ))
        val session = PlaybackSession({ if (creations++ == 0) first else second }, repo, FakeSettingsRepository(), RecordingAnalytics(), scope)
        session.play("a", listOf("a", "b"), PlaybackSurface.PHONE)
        session.stop()
        session.play("b", listOf("a", "b"), PlaybackSurface.PHONE)
        assertEquals(1, creations)
        assertTrue(second.mediaCalls.isEmpty())
        first.finish()
        assertEquals("b", session.current.value?.id)
        assertEquals("https://media.test/b", second.mediaCalls.single().first)
    }

    @Test fun aManualCompatibilityErrorDoesNotAutomaticallySwitchEngineToABackup() = runTest {
        val scope = CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler))
        val native = FakeStreamPlayer(); val compatible = FakeStreamPlayer()
        val wrapper = SwitchingStreamPlayer({ native }, { compatible }, scope)
        val settings = FakeSettingsRepository()
        BackupStreams(settings).save("a", "https://media.test/backup")
        val session = PlaybackSession({ wrapper }, FakePlaylistRepository(channels = listOf(Channel("a", "p", name="A", streamUrl="https://media.test/a"))), settings, RecordingAnalytics(), scope)
        session.play("a", listOf("a"), PlaybackSurface.PHONE)
        assertTrue(session.tryCompatibilityPlayback())
        compatible.mutableState.value = PlaybackState.Error("Compatibility playback timeout")
        assertTrue(session.state.value is PlaybackState.Error)
        assertTrue(wrapper.usingCompatibilityEngine)
        assertEquals(1, native.mediaCalls.size)
        session.retry()
        assertFalse(wrapper.usingCompatibilityEngine)
        assertEquals("https://media.test/a", native.mediaCalls.last().first)
    }

}
