package com.alicious.streambox.carplay

import com.alicious.streambox.domain.model.Channel
import com.alicious.streambox.domain.model.Playlist
import com.alicious.streambox.domain.model.SourceType
import com.alicious.streambox.fakes.FakePlaylistRepository
import com.alicious.streambox.fakes.FakeSettingsRepository
import com.alicious.streambox.fakes.FakeStreamPlayer
import com.alicious.streambox.fakes.RecordingAnalytics
import com.alicious.streambox.player.PlaybackSession
import com.alicious.streambox.player.PlaybackState
import com.alicious.streambox.player.PlaybackSurface
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class CarPlaybackTest {

    private val players = mutableListOf<FakeStreamPlayer>()
    private val repository = FakePlaylistRepository(
        playlists = listOf(Playlist(id = "p1", name = "My List", sourceType = SourceType.M3U, createdAt = 0, updatedAt = 0)),
        channels = listOf(
            Channel(id = "a", playlistId = "p1", name = "Alpha", streamUrl = "https://example.test/a.m3u8", logoUrl = "https://example.test/a.png"),
            Channel(id = "b", playlistId = "p1", name = "Beta", streamUrl = "https://example.test/b.m3u8"),
        ),
    )

    private class Fixture(val playback: CarPlayback, val session: PlaybackSession, val snapshots: MutableList<CarNowPlaying>)

    private fun TestScope.fixture(): Fixture {
        val scope = CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler))
        val session = PlaybackSession(
            { FakeStreamPlayer().also { players += it } }, repository, FakeSettingsRepository(), RecordingAnalytics(), scope,
        )
        val playback = CarPlayback(session, repository, scope)
        val snapshots = mutableListOf<CarNowPlaying>()
        playback.observe { snapshots += it }
        return Fixture(playback, session, snapshots)
    }

    @Test
    fun idle_hasNoTitle() = runTest {
        val f = fixture()
        val latest = f.snapshots.last()
        assertEquals("idle", latest.state)
        assertNull(latest.title)
    }

    @Test
    fun channel_reportsNamePlaylistLogoAndQueueEnds() = runTest {
        val f = fixture()
        f.session.play("a", listOf("a", "b"), PlaybackSurface.CAR)
        players.last().mutableState.value = PlaybackState.Playing
        val latest = f.snapshots.last()
        assertEquals("playing", latest.state)
        assertEquals("a", latest.channelId)
        assertEquals("Alpha", latest.title)
        assertEquals("My List", latest.subtitle)
        assertEquals("https://example.test/a.png", latest.logoUrl)
        assertFalse(latest.hasPrevious)
        assertTrue(latest.hasNext)
    }

    @Test
    fun stateNames_coverEveryPlaybackState() = runTest {
        val f = fixture()
        f.session.play("a", listOf("a", "b"), PlaybackSurface.CAR)
        val player = players.last()
        assertEquals("buffering", f.snapshots.last().state)
        player.mutableState.value = PlaybackState.Paused
        assertEquals("paused", f.snapshots.last().state)
        player.mutableState.value = PlaybackState.Ready
        assertEquals("playing", f.snapshots.last().state)
        player.mutableState.value = PlaybackState.Ended
        assertEquals("paused", f.snapshots.last().state)
        player.mutableState.value = PlaybackState.Error("boom https://example.test/a.m3u8")
        assertEquals("error", f.snapshots.last().state)
    }

    @Test
    fun externalMedia_reportsTitleWithoutChannel() = runTest {
        val f = fixture()
        f.session.playExternal("Cast Title", "https://cast.test/x.m3u8")
        val latest = f.snapshots.last()
        assertEquals("Cast Title", latest.title)
        assertNull(latest.channelId)
        assertNull(latest.subtitle)
        assertTrue(latest.isExternal)
        assertFalse(latest.hasNext)
    }

    @Test
    fun cancel_stopsSnapshots() = runTest {
        val scope = CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler))
        val session = PlaybackSession({ FakeStreamPlayer() }, repository, FakeSettingsRepository(), RecordingAnalytics(), scope)
        var calls = 0
        val subscription = CarPlayback(session, repository, scope).observe { calls++ }
        val before = calls
        subscription.cancel()
        session.play("a", listOf("a"), PlaybackSurface.CAR)
        assertEquals(before, calls)
    }
    @Test fun rendererSwitchNotifiesCarEvenWhenBothBackendsAreBuffering() = runTest {
        val scope = CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler))
        val wrapper = com.alicious.streambox.player.SwitchingStreamPlayer({ FakeStreamPlayer() }, { FakeStreamPlayer() }, scope)
        val session = PlaybackSession({ wrapper }, repository, FakeSettingsRepository(), RecordingAnalytics(), scope)
        val snapshots = mutableListOf<CarNowPlaying>()
        val subscription = CarPlayback(session, repository, scope).observe { snapshots += it }
        session.play("a", listOf("a"), PlaybackSurface.PHONE)
        val before = snapshots.size
        assertTrue(session.tryCompatibilityPlayback())
        assertEquals("buffering", snapshots.last().state)
        assertTrue(snapshots.size > before, "Renderer changed but the car did not redraw")
        subscription.cancel()
    }

    @Test fun rendererRevisionDoesNotReplayStaleIdleWhilePlaylistLookupIsPending() = runTest {
        val scope = CoroutineScope(backgroundScope.coroutineContext + kotlinx.coroutines.test.StandardTestDispatcher(testScheduler))
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val slowMetadata = object : com.alicious.streambox.domain.repository.PlaylistRepository by repository {
            override suspend fun getPlaylist(id: String): Playlist? {
                gate.await()
                return repository.getPlaylist(id)
            }
        }
        val wrapper = com.alicious.streambox.player.SwitchingStreamPlayer({ FakeStreamPlayer() }, { FakeStreamPlayer() }, scope)
        val session = PlaybackSession({ wrapper }, repository, FakeSettingsRepository(), RecordingAnalytics(), scope)
        val snapshots = mutableListOf<CarNowPlaying>()
        var staleIdle = 0
        val subscription = CarPlayback(session, slowMetadata, scope).observe {
            snapshots += it
            if (it.state == "idle" && session.current.value != null) staleIdle++
        }
        testScheduler.runCurrent()
        assertEquals("idle", snapshots.last().state)
        session.play("a", listOf("a"), PlaybackSurface.CAR)
        testScheduler.runCurrent()
        assertEquals(0, staleIdle, "A new renderer must not replay old idle metadata and close the car player")
        gate.complete(Unit)
        testScheduler.runCurrent()
        assertEquals("a", snapshots.last().channelId)
        subscription.cancel()
    }

}
