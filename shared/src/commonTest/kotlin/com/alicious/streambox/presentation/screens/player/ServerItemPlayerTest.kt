package com.alicious.streambox.presentation.screens.player

import androidx.lifecycle.ViewModelStore
import com.alicious.streambox.domain.model.Channel
import com.alicious.streambox.fakes.FakePlaylistRepository
import com.alicious.streambox.fakes.FakeSettingsRepository
import com.alicious.streambox.fakes.FakeStreamPlayer
import com.alicious.streambox.fakes.RecordingAnalytics
import com.alicious.streambox.player.PlaybackSession
import com.alicious.streambox.player.PlaybackSurface
import com.alicious.streambox.player.ServerEntry
import com.alicious.streambox.player.StreamPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ServerItemPlayerTest {
    private val channels = FakePlaylistRepository(channels = listOf(Channel("c", "p", name = "Channel", streamUrl = "https://example.test/c")))
    private val settings = FakeSettingsRepository()
    private val entry = ServerEntry(
        playlistId = "srv", itemId = "e1", title = "Pilot", startMillis = 0, durationMillis = 1_800_000,
        playSessionId = "psid", candidates = listOf("http://127.0.0.1:8096/direct?ApiKey=t", "http://127.0.0.1:8096/hls?ApiKey=t"),
    )

    private fun TestScope.session(engine: FakeStreamPlayer) = PlaybackSession(
        { object : StreamPlayer by engine { override fun durationMillis() = 1_800_000L } },
        channels, settings, RecordingAnalytics(),
        CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler)),
    )

    @Test fun resumeSessionAdoptsServerItemWithSeekBar() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val store = ViewModelStore()
        try {
            val engine = FakeStreamPlayer()
            val session = session(engine)
            session.playServerItem(listOf(entry), 0, PlaybackSurface.PHONE)
            engine.play()
            engine.position = 42_000
            val model = PlayerViewModel("", channels, settings, session, resumeSession = true)
            store.put("player", model)
            runCurrent()
            assertEquals(1, engine.mediaCalls.size)
            assertEquals("Pilot", model.ui.value.title)
            assertEquals("e1", model.ui.value.serverItemId)
            assertNull(model.ui.value.channel)
            advanceTimeBy(501); runCurrent()
            assertEquals(1_800_000, model.ui.value.durationMillis)
            assertEquals(42_000, model.ui.value.positionMillis)
            assertTrue(model.ui.value.seekable)
            model.seekTo(90_000)
            assertEquals(90_000, engine.seeks.last())
            assertFalse(model.ui.value.canAddSubtitles)
        } finally { store.clear(); Dispatchers.resetMain() }
    }

    @Test fun resumeSessionStartsNothing() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val store = ViewModelStore()
        try {
            val engine = FakeStreamPlayer()
            val session = session(engine)
            session.playServerItem(listOf(entry), 0, PlaybackSurface.PHONE)
            // Even with a channel id, a resumed session is only adopted: the channel is not started.
            val model = PlayerViewModel("c", channels, settings, session, resumeSession = true)
            store.put("player", model)
            runCurrent()
            assertEquals(listOf(entry.candidates[0]), engine.mediaCalls.map { it.first })
            assertNull(model.ui.value.channel)
            assertEquals("Pilot", model.ui.value.title)
        } finally { store.clear(); Dispatchers.resetMain() }
    }
}
