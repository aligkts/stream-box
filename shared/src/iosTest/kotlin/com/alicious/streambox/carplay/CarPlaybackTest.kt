package com.alicious.streambox.carplay

import com.alicious.streambox.domain.model.Channel
import com.alicious.streambox.domain.model.LocalVideo
import com.alicious.streambox.domain.model.Playlist
import com.alicious.streambox.domain.model.SourceType
import com.alicious.streambox.fakes.FakeLocalVideoRepository
import com.alicious.streambox.fakes.FakePlaylistRepository
import com.alicious.streambox.fakes.FakeSettingsRepository
import com.alicious.streambox.fakes.FakeStreamPlayer
import com.alicious.streambox.fakes.RecordingAnalytics
import com.alicious.streambox.player.EXTERNAL_SUBTITLE_ID
import com.alicious.streambox.player.PlaybackSession
import com.alicious.streambox.player.PlaybackState
import com.alicious.streambox.player.PlaybackSurface
import com.alicious.streambox.player.ServerEntry
import com.alicious.streambox.player.SubtitleTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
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
    fun serverItem_isAnOwnVideoNotACast() = runTest {
        val f = fixture()
        val entry = ServerEntry("srv", "e1", "Pilot", 0, 1_800_000, "psid", listOf("http://127.0.0.1:8096/d", "http://127.0.0.1:8096/t"))
        f.session.playServerItem(listOf(entry), 0, PlaybackSurface.CAR)
        val latest = f.snapshots.last()
        assertEquals("Pilot", latest.title)
        assertTrue(latest.isLocalVideo)
        assertNull(latest.channelId)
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

    private val en = SubtitleTrack("a:0", "English", "en")
    private val externalTrack = SubtitleTrack(EXTERNAL_SUBTITLE_ID, "Subtitle file", null, isExternal = true)

    private class SubtitleFixture(val session: PlaybackSession, val snapshots: MutableList<CarSubtitles>, val subscription: Cancellable)

    private fun TestScope.subtitleFixture(): SubtitleFixture {
        val scope = CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler))
        val videos = FakeLocalVideoRepository(
            listOf(LocalVideo("v1", "Film", "v1.mov", durationMillis = 600_000, positionMillis = 0, sizeBytes = 1, addedAt = 0, subtitleFileName = "v1.srt")),
        )
        val session = PlaybackSession(
            createPlayer = { FakeStreamPlayer().also { players += it } },
            repository = repository,
            settingsRepository = FakeSettingsRepository(),
            analytics = RecordingAnalytics(),
            scope = scope,
            localVideos = videos,
            localVideoUrl = { "file:///videos/$it" },
            positionSaveIntervalMillis = 60_000,
            localSubtitleText = { if (it == "v1.srt") "1\n00:00:01,000 --> 00:00:02,000\nHello\n" else null },
            subtitleDispatcher = UnconfinedTestDispatcher(testScheduler),
        )
        val snapshots = mutableListOf<CarSubtitles>()
        val subscription = CarPlayback(session, repository, scope).observeSubtitles { snapshots += it }
        return SubtitleFixture(session, snapshots, subscription)
    }

    @Test fun subtitles_reportTracksSelectionAndCue() = runTest {
        val f = subtitleFixture()
        f.session.playLocalVideo("v1", PlaybackSurface.CAR)
        val player = players.last()
        player.play()
        player.subtitleTracksFlow.value = listOf(en)
        player.selectedSubtitleFlow.value = "a:0"
        assertEquals(listOf(en, externalTrack), f.snapshots.last().tracks)
        assertEquals(EXTERNAL_SUBTITLE_ID, f.snapshots.last().selectedId)
        player.position = 1_500
        advanceTimeBy(250)
        assertEquals("Hello", f.snapshots.last().cue)
        f.subscription.cancel()
    }

    @Test fun subtitles_cueIsNilWhenNothingPlays() = runTest {
        val f = subtitleFixture()
        f.session.playLocalVideo("v1", PlaybackSurface.CAR)
        val player = players.last()
        player.play()
        player.position = 1_500
        advanceTimeBy(250)
        assertEquals("Hello", f.snapshots.last().cue)
        f.session.stop()
        assertEquals(CarSubtitles(emptyList(), null, null), f.snapshots.last())
        f.subscription.cancel()
    }

    @Test fun subtitles_cancelStopsUpdates() = runTest {
        val f = subtitleFixture()
        f.session.playLocalVideo("v1", PlaybackSurface.CAR)
        val player = players.last()
        player.play()
        f.subscription.cancel()
        val before = f.snapshots.size
        player.position = 1_500
        advanceTimeBy(250)
        assertEquals("Hello", f.session.subtitleCue.value)
        assertEquals(before, f.snapshots.size)
    }
}
