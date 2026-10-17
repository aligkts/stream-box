package com.alicious.streambox.player

import com.alicious.streambox.analytics.AnalyticsEvents
import com.alicious.streambox.domain.model.Channel
import com.alicious.streambox.domain.model.LocalVideo
import com.alicious.streambox.domain.repository.PlaylistRepository
import com.alicious.streambox.fakes.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class AutoCompatibilitySessionTest {
    private class SlowRelease(val backend: FakeStreamPlayer = FakeStreamPlayer()) : StreamPlayer by backend {
        var completion: (() -> Unit)? = null
        override fun releaseWhenStopped(onStopped: () -> Unit) { completion = onStopped }
        fun finish() { backend.release(); completion?.invoke() }
    }

    private val channelA = Channel("a", "p", name = "A", streamUrl = "https://media.test/a")
    private val analytics = RecordingAnalytics()
    private val settings = FakeSettingsRepository()
    private val natives = mutableListOf<FakeStreamPlayer>()
    private val compats = mutableListOf<FakeStreamPlayer>()

    private fun TestScope.testScope() = CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler))

    /** Fresh fakes per engine creation, like the real factories. */
    private fun TestScope.wrapper(native: (() -> StreamPlayer)? = null) = SwitchingStreamPlayer(
        native ?: { FakeStreamPlayer().also { natives += it } },
        { FakeStreamPlayer().also { compats += it } },
        testScope(),
    )

    private fun TestScope.session(wrapper: SwitchingStreamPlayer, vararg channels: Channel = arrayOf(channelA)) =
        PlaybackSession({ wrapper }, FakePlaylistRepository(channels = channels.toList()), settings, analytics, testScope())

    private fun autoSwitchEvents() = analytics.events.filter { it.first == AnalyticsEvents.PLAYBACK_ENGINE_AUTO_SWITCHED }

    @Test fun codecErrorSwitchesToCompatibilityWithSameUrlAndMute() = runTest {
        val wrapper = wrapper()
        val session = session(wrapper)
        session.play("a", listOf("a"), PlaybackSurface.PHONE)
        wrapper.setMuted(true)
        natives.single().fail(PlaybackErrorKind.Codec)
        assertTrue(wrapper.usingCompatibilityEngine)
        assertEquals("https://media.test/a", compats.single().mediaCalls.single().first)
        assertTrue(compats.single().isMuted())
        assertTrue(wrapper.isMuted())
        assertFalse(session.state.value is PlaybackState.Error)
        val event = autoSwitchEvents().single()
        assertEquals("codec", event.second[AnalyticsEvents.PARAM_ERROR])
        assertEquals("phone", event.second[AnalyticsEvents.PARAM_SURFACE])
        assertTrue(event.second.values.none { it.contains("media.test") })
        assertTrue(event.second.keys.none { it.contains("media.test") })
    }

    @Test fun offlineAuthAndMissingNeverSwitchEngine() = runTest {
        listOf(
            PlaybackErrorKind.Network, PlaybackErrorKind.Auth, PlaybackErrorKind.Missing,
            PlaybackErrorKind.Protected, PlaybackErrorKind.Unknown,
        ).forEach { kind ->
            natives.clear(); compats.clear()
            val settings = FakeSettingsRepository()
            BackupStreams(settings).save("a", "https://media.test/backup")
            val wrapper = wrapper()
            val session = PlaybackSession({ wrapper }, FakePlaylistRepository(channels = listOf(channelA)), settings, analytics, testScope())
            session.play("a", listOf("a"), PlaybackSurface.PHONE)
            natives.single().fail(kind)
            assertFalse(wrapper.usingCompatibilityEngine, "$kind")
            assertTrue(compats.isEmpty(), "$kind")
            assertEquals("https://media.test/backup", natives.single().mediaCalls.last().first, "$kind")
            session.stop()
        }
        assertTrue(autoSwitchEvents().isEmpty())
    }

    @Test fun autoSwitchWaitsForNativeStopBeforeCompatibilityLoads() = runTest {
        val native = SlowRelease()
        val wrapper = wrapper { native }
        val session = session(wrapper)
        session.play("a", listOf("a"), PlaybackSurface.PHONE)
        native.backend.fail(PlaybackErrorKind.Codec)
        assertTrue(compats.single().mediaCalls.isEmpty())
        native.finish()
        assertEquals(1, compats.single().mediaCalls.size)
        assertTrue(wrapper.usingCompatibilityEngine)
    }

    @Test fun autoRecoveryIsBoundedAcrossBackups() = runTest {
        BackupStreams(settings).save("a", "https://media.test/b1\nhttps://media.test/b2")
        val wrapper = wrapper()
        val session = session(wrapper)
        session.play("a", listOf("a"), PlaybackSurface.PHONE)
        repeat(10) {
            val current = if (wrapper.usingCompatibilityEngine) compats.last() else natives.last()
            if (session.state.value !is PlaybackState.Error) current.fail(PlaybackErrorKind.Codec)
        }
        val calls = natives.flatMap { it.mediaCalls } + compats.flatMap { it.mediaCalls }
        assertEquals(6, calls.size)
        assertEquals(
            listOf("a", "a", "b1", "b1", "b2", "b2").map { "https://media.test/$it" },
            (natives.zip(compats).flatMap { (n, c) -> n.mediaCalls + c.mediaCalls }).map { it.first },
        )
        assertTrue(session.state.value is PlaybackState.Error)
        assertEquals(1, analytics.events.count { it.first == AnalyticsEvents.CHANNEL_PLAY_FAILED })
        assertEquals(3, autoSwitchEvents().size)
    }

    @Test fun stopDuringAutoSwitchLeavesSessionIdle() = runTest {
        val native = SlowRelease()
        val wrapper = wrapper { native }
        val session = session(wrapper)
        session.play("a", listOf("a"), PlaybackSurface.PHONE)
        native.backend.fail(PlaybackErrorKind.Codec)
        session.stop()
        native.finish()
        assertTrue(compats.all { it.mediaCalls.isEmpty() })
        assertEquals(PlaybackState.Idle, session.state.value)
    }

    @Test fun pauseDuringAutoSwitchStaysPaused() = runTest {
        val native = SlowRelease()
        val wrapper = wrapper { native }
        val session = session(wrapper)
        session.play("a", listOf("a"), PlaybackSurface.PHONE)
        native.backend.fail(PlaybackErrorKind.Codec)
        session.pause()
        native.finish()
        assertEquals(PlaybackState.Paused, compats.single().state.value)
        assertEquals(PlaybackState.Paused, session.state.value)
    }

    @Test fun localVideoAutoSwitchKeepsResumePosition() = runTest {
        val videos = FakeLocalVideoRepository(
            listOf(LocalVideo("v1", "Film", "f.mkv", durationMillis = 600_000, positionMillis = 60_000, sizeBytes = 1, addedAt = 0)),
        )
        val wrapper = wrapper()
        val session = PlaybackSession(
            createPlayer = { wrapper },
            repository = FakePlaylistRepository(),
            settingsRepository = settings,
            analytics = analytics,
            scope = testScope(),
            localVideos = videos,
            localVideoUrl = { "file:///videos/$it" },
        )
        session.playLocalVideo("v1", PlaybackSurface.PHONE)
        natives.single().fail(PlaybackErrorKind.Container)
        assertTrue(wrapper.usingCompatibilityEngine)
        assertEquals("file:///videos/f.mkv", compats.single().mediaCalls.single().first)
        assertTrue(compats.single().seeks.isEmpty())
        compats.single().play()
        assertEquals(listOf(60_000L), compats.single().seeks)
        session.stop()
    }

    @Test fun carConnectionChangeRestoresNativeAndAllowsOneNewAutoSwitch() = runTest {
        val wrapper = wrapper()
        val session = session(wrapper)
        session.play("a", listOf("a"), PlaybackSurface.PHONE)
        natives.last().fail(PlaybackErrorKind.Codec)
        assertTrue(wrapper.usingCompatibilityEngine)
        session.carConnected = true
        assertFalse(wrapper.usingCompatibilityEngine)
        assertEquals(2, natives.size)
        natives.last().fail(PlaybackErrorKind.Codec)
        assertTrue(wrapper.usingCompatibilityEngine)
        assertEquals(2, compats.size)
        compats.last().fail(PlaybackErrorKind.Codec)
        assertEquals(2, compats.size)
        assertEquals(2, natives.size)
        assertTrue(session.state.value is PlaybackState.Error)
        assertEquals(2, autoSwitchEvents().size)
    }

    @Test fun nativeAfterAutoSwitchOnTheSameCandidateDoesNotSwitchAgain() = runTest {
        val wrapper = wrapper()
        val session = session(wrapper)
        session.play("a", listOf("a"), PlaybackSurface.PHONE)
        natives.last().fail(PlaybackErrorKind.Codec)
        session.useNativePlayback()
        natives.last().fail(PlaybackErrorKind.Codec)
        assertFalse(wrapper.usingCompatibilityEngine)
        assertEquals(1, compats.size)
        assertTrue(session.state.value is PlaybackState.Error)
    }

    @Test fun retryAllowsAFreshAutoSwitch() = runTest {
        val wrapper = wrapper()
        val session = session(wrapper)
        session.play("a", listOf("a"), PlaybackSurface.PHONE)
        natives.last().fail(PlaybackErrorKind.Codec)
        compats.last().fail(PlaybackErrorKind.Codec)
        assertTrue(session.state.value is PlaybackState.Error)
        session.retry()
        assertFalse(wrapper.usingCompatibilityEngine)
        natives.last().fail(PlaybackErrorKind.Codec)
        assertTrue(wrapper.usingCompatibilityEngine)
        assertEquals(2, compats.size)
    }

    @Test fun errorWhileTheNextChannelLoadsDoesNotAutoSwitchTheOldOne() = runTest {
        var gate: CompletableDeferred<Unit>? = null
        val channelB = Channel("b", "p", name = "B", streamUrl = "https://media.test/b")
        val fake = FakePlaylistRepository(channels = listOf(channelA, channelB))
        val repo = object : PlaylistRepository by fake {
            override suspend fun getChannel(id: String): Channel? { gate?.await(); return fake.getChannel(id) }
        }
        val wrapper = wrapper()
        val session = PlaybackSession({ wrapper }, repo, settings, analytics, testScope())
        session.play("a", listOf("a", "b"), PlaybackSurface.PHONE)
        gate = CompletableDeferred()
        session.next()
        natives.single().fail(PlaybackErrorKind.Codec) // the old channel, while B is still being looked up
        assertTrue(compats.isEmpty())
        assertTrue(autoSwitchEvents().isEmpty())
        gate.complete(Unit)
        assertEquals("https://media.test/b", natives.single().mediaCalls.last().first)
        natives.single().fail(PlaybackErrorKind.Codec)
        assertEquals("https://media.test/b", compats.single().mediaCalls.single().first)
    }

    @Test fun externalMediaStillCannotSelectCompatibility() = runTest {
        val wrapper = wrapper()
        val session = session(wrapper)
        session.playExternal("Cast", "https://media.test/cast")
        natives.single().fail(PlaybackErrorKind.Codec)
        assertFalse(wrapper.usingCompatibilityEngine)
        assertTrue(compats.isEmpty())
        assertTrue(session.state.value is PlaybackState.Error)
        assertTrue(autoSwitchEvents().isEmpty())
    }

    @Test fun activePictureInPictureSuppressesTheAutoSwitch() = runTest {
        BackupStreams(settings).save("a", "https://media.test/backup")
        val wrapper = wrapper()
        val session = session(wrapper)
        session.play("a", listOf("a"), PlaybackSurface.PHONE)
        natives.single().pictureInPictureActive = true
        natives.single().fail(PlaybackErrorKind.Codec)
        assertFalse(wrapper.usingCompatibilityEngine)
        assertTrue(compats.isEmpty())
        assertEquals("https://media.test/backup", natives.single().mediaCalls.last().first)
        natives.single().fail(PlaybackErrorKind.Codec)
        assertTrue(compats.isEmpty())
        assertTrue(session.state.value is PlaybackState.Error)
        assertTrue(autoSwitchEvents().isEmpty())
    }

    @Test fun externalVideoRouteSuppressesTheAutoSwitch() = runTest {
        val wrapper = wrapper()
        val session = session(wrapper)
        session.play("a", listOf("a"), PlaybackSurface.PHONE)
        natives.single().externalVideoRouteActive = true
        natives.single().fail(PlaybackErrorKind.Codec)
        assertTrue(compats.isEmpty())
        assertTrue(session.state.value is PlaybackState.Error)
    }

    @Test fun watchingOnThePhoneWhileACarIsConnectedSuppressesTheAutoSwitch() = runTest {
        BackupStreams(settings).save("a", "https://media.test/backup")
        val wrapper = wrapper()
        val session = session(wrapper)
        session.carConnected = true
        session.watchOnPhone = true
        session.play("a", listOf("a"), PlaybackSurface.PHONE)
        natives.single().fail(PlaybackErrorKind.Codec)
        assertTrue(compats.isEmpty())
        assertEquals("https://media.test/backup", natives.single().mediaCalls.last().first)
        natives.single().fail(PlaybackErrorKind.Codec)
        assertTrue(compats.isEmpty())
        assertTrue(session.state.value is PlaybackState.Error)
        assertTrue(autoSwitchEvents().isEmpty())
    }

    @Test fun aConnectedCarWithoutWatchOnPhoneStillAutoSwitches() = runTest {
        val wrapper = wrapper()
        val session = session(wrapper)
        session.carConnected = true
        session.play("a", listOf("a"), PlaybackSurface.PHONE)
        natives.last().fail(PlaybackErrorKind.Codec)
        assertTrue(wrapper.usingCompatibilityEngine)
        assertEquals(1, autoSwitchEvents().size)
    }

    @Test fun carDisconnectClearsWatchOnPhone() = runTest {
        val session = session(wrapper())
        session.carConnected = true
        session.watchOnPhone = true
        session.carConnected = false
        assertFalse(session.watchOnPhone)
        session.watchOnPhone = true
        assertFalse(session.watchOnPhone, "Watch-on-phone needs a connected car")
    }

    @Test fun anErrorAfterPauseWithNoSwitchPendingDoesNotRecover() = runTest {
        BackupStreams(settings).save("a", "https://media.test/backup")
        val wrapper = wrapper()
        val session = session(wrapper)
        session.play("a", listOf("a"), PlaybackSurface.PHONE)
        natives.single().play()
        session.pause()
        natives.single().fail(PlaybackErrorKind.Codec)
        assertTrue(compats.isEmpty())
        assertEquals(1, natives.single().mediaCalls.size)
        assertTrue(session.state.value is PlaybackState.Error)
        assertTrue(autoSwitchEvents().isEmpty())
    }

    @Test fun localVideoAutoSwitchMidPlaybackNeverResumesFromAZeroRead() = runTest {
        val videos = FakeLocalVideoRepository(
            listOf(LocalVideo("v1", "Film", "f.mkv", durationMillis = 600_000, positionMillis = 60_000, sizeBytes = 1, addedAt = 0)),
        )
        val wrapper = wrapper()
        val session = PlaybackSession(
            createPlayer = { wrapper },
            repository = FakePlaylistRepository(),
            settingsRepository = settings,
            analytics = analytics,
            scope = testScope(),
            localVideos = videos,
            localVideoUrl = { "file:///videos/$it" },
        )
        session.playLocalVideo("v1", PlaybackSurface.PHONE)
        natives.single().play() // the resume seek to 60 s happens here
        assertEquals(listOf(60_000L), natives.single().seeks)
        natives.single().position = 0 // the failing engine reports 0
        natives.single().fail(PlaybackErrorKind.Container)
        assertTrue(wrapper.usingCompatibilityEngine)
        compats.single().play()
        assertEquals(listOf(60_000L), compats.single().seeks)
        session.stop()
    }

    @Test fun localVideoAutoSwitchResumesFromTheLaterOfReadAndSavedPosition() = runTest {
        val videos = FakeLocalVideoRepository(
            listOf(LocalVideo("v1", "Film", "f.mkv", durationMillis = 600_000, positionMillis = 60_000, sizeBytes = 1, addedAt = 0)),
        )
        val wrapper = wrapper()
        val session = PlaybackSession(
            createPlayer = { wrapper },
            repository = FakePlaylistRepository(),
            settingsRepository = settings,
            analytics = analytics,
            scope = testScope(),
            localVideos = videos,
            localVideoUrl = { "file:///videos/$it" },
        )
        session.playLocalVideo("v1", PlaybackSurface.PHONE)
        natives.single().play()
        natives.single().position = 90_000
        testScheduler.advanceTimeBy(5_001) // periodic save records 90 s
        natives.single().position = 0
        natives.single().fail(PlaybackErrorKind.Container)
        compats.single().play()
        assertEquals(listOf(90_000L), compats.single().seeks)
        session.stop()

        val second = wrapper()
        val again = PlaybackSession(
            createPlayer = { second },
            repository = FakePlaylistRepository(),
            settingsRepository = settings,
            analytics = analytics,
            scope = testScope(),
            localVideos = videos,
            localVideoUrl = { "file:///videos/$it" },
        )
        again.playLocalVideo("v1", PlaybackSurface.PHONE)
        natives.last().play()
        natives.last().position = 120_000 // read at error time is later than the last save
        natives.last().fail(PlaybackErrorKind.Container)
        compats.last().play()
        assertEquals(listOf(120_000L), compats.last().seeks)
        again.stop()
    }
}
