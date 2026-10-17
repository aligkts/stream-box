package com.alicious.streambox.presentation.screens.player

import androidx.lifecycle.ViewModelStore
import com.alicious.streambox.domain.model.Channel
import com.alicious.streambox.domain.model.LocalVideo
import com.alicious.streambox.fakes.*
import com.alicious.streambox.player.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class LocalVideoPlayerTest {
    private val video = LocalVideo("v1", "Holiday", "private.mov", 600_000, 120_000, 1, 0)
    private val channels = FakePlaylistRepository(channels = listOf(Channel("c", "p", name = "Old channel", streamUrl = "https://example.test/c")))
    private val settings = FakeSettingsRepository()

    @Test fun opensLocalVideoWithResumeSeekAndChannelControlsDisabled() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val store = ViewModelStore()
        try {
            val engine = FakeStreamPlayer()
            val session = PlaybackSession({ object : StreamPlayer by engine { override fun durationMillis() = 600_000L } }, channels, settings,
                RecordingAnalytics(), backgroundScope, FakeLocalVideoRepository(listOf(video)), { "file:///videos/$it" })
            val model = PlayerViewModel("", channels, settings, session, initialLocalVideoId = "v1")
            store.put("player", model)
            runCurrent()
            assertEquals("file:///videos/private.mov", engine.mediaCalls.single().first)
            engine.play()
            runCurrent()
            assertEquals(listOf(120_000L), engine.seeks)
            assertEquals("Holiday", model.ui.value.title)
            assertNull(model.ui.value.channel)
            assertFalse(model.ui.value.compatibilityAvailable)
            assertFalse(model.ui.value.hasNext || model.ui.value.hasPrevious)
            advanceTimeBy(501); runCurrent()
            assertEquals(600_000, model.ui.value.durationMillis)
            assertEquals(120_000, model.ui.value.positionMillis)
            model.seekTo(900_000)
            assertEquals(600_000, engine.seeks.last())
            session.carConnected = true
            assertEquals(PlayerMode.Remote, model.ui.value.mode)
        } finally { store.clear(); Dispatchers.resetMain() }
    }

    @Test fun reopeningSameLocalVideoAdoptsPausedSessionAndClearsStaleChannelTitle() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val store = ViewModelStore()
        try {
            val engine = FakeStreamPlayer()
            val session = PlaybackSession({ engine }, channels, settings, RecordingAnalytics(),
                CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler)),
                FakeLocalVideoRepository(listOf(video)), { "file:///videos/$it" })
            val first = PlayerViewModel("c", channels, settings, session)
            store.put("first", first)
            assertEquals("Old channel", first.ui.value.channel?.name)
            session.playLocalVideo("v1", PlaybackSurface.PHONE)
            engine.play(); engine.position = 234_000; engine.pause()
            val reopened = PlayerViewModel("", channels, settings, session, initialLocalVideoId = "v1")
            store.put("second", reopened)
            assertEquals(2, engine.mediaCalls.size)
            assertEquals(234_000, engine.position)
            assertEquals(PlaybackState.Paused, session.state.value)
            assertEquals("Holiday", first.ui.value.title)
            assertNull(first.ui.value.channel)
            assertEquals("Holiday", reopened.ui.value.title)
            reopened.seekTo(10_000) // Unknown duration must not expose seeking.
            assertEquals(listOf(120_000L), engine.seeks)
            session.play("c", listOf("c"), PlaybackSurface.CAR)
            reopened.retry()
            assertEquals("https://example.test/c", engine.mediaCalls.last().first)
        } finally { store.clear(); Dispatchers.resetMain() }
    }
    @Test fun missingFileShowsActionableErrorAndRetryResolvesFileAgain() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val store = ViewModelStore()
        try {
            var available = false
            val engine = FakeStreamPlayer()
            val session = PlaybackSession({ engine }, channels, settings, RecordingAnalytics(),
                CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler)),
                FakeLocalVideoRepository(listOf(video)), { if (available) "file:///videos/$it" else null })
            val model = PlayerViewModel("", channels, settings, session, initialLocalVideoId = "v1")
            store.put("player", model)
            assertTrue(model.playbackState.value is PlaybackState.Error)
            assertEquals("Video unavailable. Import it again from Files or Photos.", model.ui.value.friendlyError)
            assertEquals("Holiday", model.ui.value.title)
            assertNull(model.ui.value.channel)
            assertTrue(engine.mediaCalls.isEmpty())
            available = true
            model.retry()
            assertEquals("file:///videos/private.mov", engine.mediaCalls.single().first)
            engine.play()
            assertEquals(listOf(120_000L), engine.seeks)
            assertNull(model.ui.value.friendlyError)
        } finally { store.clear(); Dispatchers.resetMain() }
    }

    @Test fun aCompletedVideoCanBeSelectedAgainAndPlayAlsoRewinds() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val store = ViewModelStore()
        try {
            val engine = FakeStreamPlayer()
            val repo = FakeLocalVideoRepository(listOf(video))
            val scope = CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler))
            val session = PlaybackSession({ object : StreamPlayer by engine { override fun durationMillis() = 600_000L } }, channels, settings, RecordingAnalytics(), scope, repo, { "file:///videos/$it" })
            session.playLocalVideo("v1", PlaybackSurface.PHONE); engine.play()
            engine.position = 600_000; engine.pause()
            val list = com.alicious.streambox.presentation.screens.videos.VideosViewModel(repo, session)
            store.put("list", list)
            list.play(video)
            assertEquals(2, engine.mediaCalls.size, "Selecting a completed video must restart it")
            engine.play()
            assertEquals(listOf(120_000L), engine.seeks, "Restart at EOF must not seek back to the old saved position")
            engine.position = 600_000; engine.pause()
            session.resume()
            assertEquals(0, engine.seeks.last(), "Play at the end must rewind")
        } finally { store.clear(); Dispatchers.resetMain() }
    }

    @Test fun openingAnAlreadyFailedVideoDoesNotClearItsErrorByCreatingAPlayer() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val store = ViewModelStore()
        try {
            var creations = 0
            val scope = CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler))
            val session = PlaybackSession({ creations++; FakeStreamPlayer() }, channels, settings, RecordingAnalytics(), scope, FakeLocalVideoRepository(listOf(video)), { null })
            session.playLocalVideo("v1", PlaybackSurface.PHONE)
            assertTrue(session.state.value is PlaybackState.Error)
            val model = PlayerViewModel("", channels, settings, session, initialLocalVideoId = "v1")
            store.put("player", model)
            assertTrue(session.state.value is PlaybackState.Error)
            assertEquals(0, creations, "Adopting a failed item must not allocate and reset the session")
        } finally { store.clear(); Dispatchers.resetMain() }
    }

}
