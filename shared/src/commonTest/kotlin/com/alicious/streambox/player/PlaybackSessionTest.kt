package com.alicious.streambox.player

import com.alicious.streambox.analytics.AnalyticsEvents
import com.alicious.streambox.domain.model.Channel
import com.alicious.streambox.domain.model.Playlist
import com.alicious.streambox.domain.model.SourceType
import com.alicious.streambox.domain.repository.PlaylistRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import com.alicious.streambox.domain.repository.ChannelHealthRepository
import com.alicious.streambox.fakes.FakeChannelHealthRepository
import com.alicious.streambox.fakes.FakePlaylistRepository
import com.alicious.streambox.fakes.FakeSettingsRepository
import com.alicious.streambox.fakes.FakeStreamPlayer
import com.alicious.streambox.fakes.RecordingAnalytics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class PlaybackSessionTest {

    private val players = mutableListOf<FakeStreamPlayer>()
    private val repository = FakePlaylistRepository(
        playlists = listOf(
            Playlist(
                id = "p1", name = "List", sourceType = SourceType.M3U,
                userAgent = "PlaylistUA", createdAt = 0, updatedAt = 0,
            ),
            Playlist(id = "p2", name = "Plain", sourceType = SourceType.M3U, createdAt = 0, updatedAt = 0),
        ),
        channels = listOf(
            channel("a"), channel("b"), channel("c"),
            channel("z", playlistId = "p2"),
            channel("a2", name = "A HD"), channel("a3", name = "a"),
            channel("zz", name = "A", playlistId = "p2"),
        ),
    )
    private val settings = FakeSettingsRepository(defaultUserAgent = "SettingsUA")
    private val analytics = RecordingAnalytics()
    private val queue = listOf("a", "b", "c")

    private val health = FakeChannelHealthRepository()

    private fun channel(id: String, playlistId: String = "p1", name: String = id) = Channel(
        id = id, playlistId = playlistId, name = name, streamUrl = "https://example.test/$id.m3u8",
    )

    private fun TestScope.testScope() = CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler))

    private fun TestScope.session(
        source: PlaylistRepository = repository,
        health: ChannelHealthRepository? = null,
        createPlayer: () -> StreamPlayer = { FakeStreamPlayer().also { players += it } },
    ) = PlaybackSession(
        createPlayer = createPlayer,
        repository = source,
        settingsRepository = settings,
        analytics = analytics,
        scope = testScope(),
        health = health,
    )

    /** Observing channels waits for [gate]: the automatic-candidate lookup is still pending until it opens. */
    private fun gated(gate: CompletableDeferred<Unit>) = object : PlaylistRepository by repository {
        override fun observeChannels(playlistId: String, categoryId: String?, query: String?): Flow<List<Channel>> =
            flow { gate.await(); emitAll(repository.observeChannels(playlistId, categoryId, query)) }
    }

    private val player get() = players.last()

    @Test fun browserMediaIsNotACast() = runTest {
        val session = session()
        session.play("a", queue, PlaybackSurface.PHONE)
        session.playBrowser("https://browser.test/secret?token=private", PlaybackSurface.PHONE)
        assertEquals("Browser video", session.external.value?.title)
        assertTrue(session.external.value?.isBrowser == true)
        assertNull(session.current.value)
        assertFalse(session.hasNext.value)
        assertFalse(session.hasPrevious.value)
        players.last().mutableState.value = PlaybackState.Playing
        players.last().mutableState.value = PlaybackState.Error("failed")
        assertFalse(analytics.events.any { it.first == AnalyticsEvents.CAST_PLAY_SUCCEEDED || it.first == AnalyticsEvents.CAST_PLAY_FAILED })
        assertFalse(analytics.events.any { it.second.values.any { value -> "private" in value || "browser.test" in value } })
    }

    @Test
    fun play_setsCurrentAndStartsMedia() = runTest {
        val session = session()
        session.play("b", queue, PlaybackSurface.CAR)
        assertEquals("b", session.current.value?.id)
        assertEquals("https://example.test/b.m3u8", player.mediaCalls.single().first)
    }

    @Test
    fun next_movesThroughQueue() = runTest {
        val session = session()
        session.play("a", queue, PlaybackSurface.PHONE)
        assertFalse(session.hasPrevious.value)
        assertTrue(session.hasNext.value)
        session.next()
        assertEquals("b", session.current.value?.id)
        assertTrue(session.hasPrevious.value)
    }

    @Test
    fun next_atEnd_doesNothing() = runTest {
        val session = session()
        session.play("c", queue, PlaybackSurface.PHONE)
        session.next()
        assertEquals("c", session.current.value?.id)
        assertFalse(session.hasNext.value)
        assertEquals(1, player.mediaCalls.size)
    }

    @Test
    fun previous_atStart_doesNothing() = runTest {
        val session = session()
        session.play("a", queue, PlaybackSurface.PHONE)
        session.previous()
        assertEquals("a", session.current.value?.id)
        assertFalse(session.hasPrevious.value)
    }

    @Test
    fun play_unknownChannelId_keepsCurrentAndDoesNotThrow() = runTest {
        val session = session()
        session.play("a", queue, PlaybackSurface.PHONE)
        session.play("gone", queue, PlaybackSurface.PHONE)
        assertEquals("a", session.current.value?.id)
        assertEquals(1, player.mediaCalls.size)
    }

    @Test
    fun next_toChannelDeletedSincePlay_keepsCurrent() = runTest {
        val session = session()
        session.play("a", queue, PlaybackSurface.CAR)
        repository.channels.value = repository.channels.value.filterNot { it.id == "b" }
        session.next()
        assertEquals("a", session.current.value?.id)
    }

    @Test
    fun play_channelMissingFromQueue_playsItAlone() = runTest {
        val session = session()
        session.play("z", queue, PlaybackSurface.CAR)
        assertEquals("z", session.current.value?.id)
        assertFalse(session.hasNext.value)
        assertFalse(session.hasPrevious.value)
    }

    @Test
    fun play_usesPlaylistUserAgentBeforeSettingsDefault() = runTest {
        val session = session()
        session.play("a", queue, PlaybackSurface.PHONE)
        assertEquals("PlaylistUA", player.mediaCalls.last().second)
        session.play("z", listOf("z"), PlaybackSurface.PHONE)
        assertEquals("SettingsUA", player.mediaCalls.last().second)
    }

    @Test
    fun reachingPlaying_marksWatchedOnce() = runTest {
        val session = session()
        session.play("a", queue, PlaybackSurface.CAR)
        player.mutableState.value = PlaybackState.Playing
        player.mutableState.value = PlaybackState.Paused
        player.mutableState.value = PlaybackState.Playing
        assertEquals(listOf("a"), repository.watched)
    }

    @Test
    fun playSuccess_isTrackedOncePerChannelWithSurface() = runTest {
        val session = session()
        session.play("a", queue, PlaybackSurface.CAR)
        player.mutableState.value = PlaybackState.Playing
        player.mutableState.value = PlaybackState.Buffering
        player.mutableState.value = PlaybackState.Playing
        val succeeded = analytics.events.filter { it.first == AnalyticsEvents.CHANNEL_PLAY_SUCCEEDED }
        assertEquals(1, succeeded.size)
        assertEquals("car", succeeded.single().second[AnalyticsEvents.PARAM_SURFACE])
    }

    @Test
    fun playError_isTrackedOnceAndNeverCarriesUrl() = runTest {
        val session = session()
        session.play("b", queue, PlaybackSurface.PHONE)
        player.mutableState.value = PlaybackState.Error("boom https://example.test/b.m3u8")
        val failed = analytics.events.filter { it.first == AnalyticsEvents.CHANNEL_PLAY_FAILED }
        assertEquals(1, failed.size)
        assertTrue(analytics.events.none { (_, params) -> params.values.any { "example.test" in it } })
    }

    @Test
    fun liveActivityPause_whileBuffering_pauses() = runTest {
        val session = session()
        session.play("a", queue, PlaybackSurface.CAR)
        player.mutableState.value = PlaybackState.Buffering
        session.setPlaying(false)
        assertEquals(PlaybackState.Paused, session.state.value) // togglePlayPause() would have resumed here
        session.setPlaying(true)
        assertEquals(PlaybackState.Playing, session.state.value)
    }

    @Test
    fun mutedStateSurvivesChannelChange() = runTest {
        val session = session()
        session.play("a", queue, PlaybackSurface.PHONE)
        session.player.setMuted(true)
        session.next()
        assertTrue(session.player.isMuted())
    }

    @Test
    fun onPhonePlayerClosed_withCarConnected_keepsPlaying() = runTest {
        val session = session()
        session.play("a", queue, PlaybackSurface.CAR)
        session.carConnected = true
        session.onPhonePlayerClosed()
        assertFalse(player.released)
        assertEquals("a", session.current.value?.id)
    }

    @Test
    fun onPhonePlayerClosed_withoutCar_keepsPlayingForTheMiniPlayer() = runTest {
        val session = session()
        session.play("a", queue, PlaybackSurface.PHONE)
        session.onPhonePlayerClosed()
        assertFalse(player.released)
        assertEquals("a", session.current.value?.id)
    }

    @Test
    fun playAfterStop_createsFreshPlayer() = runTest {
        val session = session()
        session.play("a", queue, PlaybackSurface.PHONE)
        session.stop()
        session.play("b", queue, PlaybackSurface.PHONE)
        assertEquals(2, players.size)
        assertEquals("https://example.test/b.m3u8", player.mediaCalls.single().first)
        player.mutableState.value = PlaybackState.Playing
        assertEquals(PlaybackState.Playing, session.state.value)
    }

    @Test
    fun playExternal_startsMediaAndExposesTitle() = runTest {
        val session = session()
        session.playExternal("Movie", "https://cast.test/movie.m3u8")
        assertEquals("https://cast.test/movie.m3u8", player.mediaCalls.single().first)
        assertEquals("Movie", session.external.value?.title)
        assertNull(session.current.value)
    }

    @Test
    fun playExternal_disablesNextAndPrevious() = runTest {
        val session = session()
        session.play("b", queue, PlaybackSurface.CAR)
        session.playExternal(null, "https://cast.test/movie.m3u8")
        assertFalse(session.hasNext.value)
        assertFalse(session.hasPrevious.value)
        session.next()
        assertEquals(2, player.mediaCalls.size)
    }

    @Test
    fun playExternal_doesNotMarkWatched() = runTest {
        val session = session()
        session.playExternal("Movie", "https://cast.test/movie.m3u8")
        player.mutableState.value = PlaybackState.Playing
        assertTrue(repository.watched.isEmpty())
    }

    @Test
    fun playExternal_callsOnFirstPlayingOnce() = runTest {
        val session = session()
        var calls = 0
        session.playExternal("Movie", "https://cast.test/movie.m3u8") { calls++ }
        player.mutableState.value = PlaybackState.Playing
        player.mutableState.value = PlaybackState.Paused
        player.mutableState.value = PlaybackState.Playing
        assertEquals(1, calls)
    }

    @Test
    fun playExternal_failure_neverCallsOnFirstPlaying() = runTest {
        val session = session()
        var calls = 0
        session.playExternal("Movie", "https://cast.test/movie.m3u8") { calls++ }
        player.mutableState.value = PlaybackState.Error("boom")
        assertEquals(0, calls)
        assertEquals(1, analytics.events.count { it.first == AnalyticsEvents.CAST_PLAY_FAILED })
    }

    @Test
    fun playExternal_tracksCastEventsWithoutUrlOrTitle() = runTest {
        val session = session()
        session.playExternal("Secret Title", "https://cast.test/movie.m3u8")
        player.mutableState.value = PlaybackState.Playing
        player.mutableState.value = PlaybackState.Buffering
        player.mutableState.value = PlaybackState.Playing
        assertEquals(1, analytics.events.count { it.first == AnalyticsEvents.CAST_PLAY_SUCCEEDED })
        assertTrue(analytics.events.none { it.first == AnalyticsEvents.CHANNEL_PLAY_SUCCEEDED })
        assertTrue(
            analytics.events.none { (_, params) ->
                params.values.any { "cast.test" in it || "Secret" in it }
            },
        )
    }

    @Test
    fun playExternal_usesSettingsUserAgent() = runTest {
        val session = session()
        session.playExternal(null, "https://cast.test/movie.m3u8")
        assertEquals("SettingsUA", player.mediaCalls.single().second)
    }

    @Test
    fun playChannelAfterExternal_clearsExternal() = runTest {
        val session = session()
        session.playExternal("Movie", "https://cast.test/movie.m3u8")
        session.play("a", queue, PlaybackSurface.CAR)
        assertNull(session.external.value)
        assertEquals("a", session.current.value?.id)
    }

    @Test
    fun stop_clearsExternal() = runTest {
        val session = session()
        session.playExternal("Movie", "https://cast.test/movie.m3u8")
        session.stop()
        assertNull(session.external.value)
    }

    @Test
    fun pause_pausesActivePlayer() = runTest {
        val session = session()
        session.playExternal("Movie", "https://cast.test/movie.m3u8")
        player.mutableState.value = PlaybackState.Playing
        session.pause()
        assertEquals(PlaybackState.Paused, session.state.value)
    }
    @Test
    fun failedChannel_triesSavedBackupWithoutChangingChannel() = runTest {
        settings.setValue("channel_backup_urls:b", "https://backup.test/one.m3u8\nhttps://backup.test/two.m3u8")
        val session = session()
        session.play("b", queue, PlaybackSurface.PHONE)
        player.mutableState.value = PlaybackState.Error("unavailable")
        assertEquals("https://backup.test/one.m3u8", player.mediaCalls.last().first)
        assertEquals("b", session.current.value?.id)
        player.mutableState.value = PlaybackState.Error("unavailable")
        assertEquals("https://backup.test/two.m3u8", player.mediaCalls.last().first)
        player.mutableState.value = PlaybackState.Error("unavailable")
        assertEquals(3, player.mediaCalls.size)
        assertTrue(session.state.value is PlaybackState.Error)
        session.retry()
        assertEquals("https://example.test/b.m3u8", player.mediaCalls.last().first)
    }

    @Test
    fun changingChannelOrCasting_doesNotUsePreviousBackups() = runTest {
        settings.setValue("channel_backup_urls:a", "https://backup.test/one.m3u8")
        val session = session()
        session.play("a", queue, PlaybackSurface.PHONE)
        session.next()
        player.mutableState.value = PlaybackState.Error("unavailable")
        assertEquals("https://example.test/b.m3u8", player.mediaCalls.last().first)
        session.playExternal("Cast", "https://cast.test/live")
        player.mutableState.value = PlaybackState.Error("unavailable")
        assertEquals("https://cast.test/live", player.mediaCalls.last().first)
    }

    @Test
    fun sleepTimer_survivesClosingScreenAndPausesWithoutReleasing() = runTest {
        val session = session()
        session.play("a", queue, PlaybackSurface.PHONE)
        player.play()
        session.setSleepTimer(1)
        session.onPhonePlayerClosed()
        advanceTimeBy(60_000)
        runCurrent()
        assertEquals(PlaybackState.Paused, session.state.value)
        assertFalse(player.released)
        assertNull(session.sleepTimer.value.minutes)
    }

    @Test
    fun stop_cancelsSleepTimerBeforeAnotherChannelStarts() = runTest {
        val session = session()
        session.play("a", queue, PlaybackSurface.PHONE)
        session.setSleepTimer(1)
        session.stop()
        session.play("b", queue, PlaybackSurface.PHONE)
        player.play()
        advanceTimeBy(60_000)
        runCurrent()
        assertEquals(PlaybackState.Playing, session.state.value)
    }

    @Test
    fun errorAfterSleepTimerExpires_doesNotStartBackup() = runTest {
        settings.setValue("channel_backup_urls:a", "https://backup.test/one.m3u8")
        val session = session()
        session.play("a", queue, PlaybackSurface.PHONE)
        session.setSleepTimer(1)
        advanceTimeBy(60_000)
        runCurrent()
        player.mutableState.value = PlaybackState.Error("late failure")
        assertEquals(1, player.mediaCalls.size)
        session.resume()
        assertEquals(2, player.mediaCalls.size)
    }

    @Test
    fun errorWhileNextChannelLookupIsPending_doesNotStartOldBackup() = runTest {
        settings.setValue("channel_backup_urls:a", "https://backup.test/one.m3u8")
        val slowRepository = object : PlaylistRepository by repository {
            override suspend fun getChannel(id: String): Channel? {
                if (id == "b") delay(1_000)
                return repository.getChannel(id)
            }
        }
        val session = session(slowRepository)
        session.play("a", queue, PlaybackSurface.PHONE)
        session.next()
        player.mutableState.value = PlaybackState.Error("old failure")
        assertEquals(1, player.mediaCalls.size)
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals("b", session.current.value?.id)
        assertEquals("https://example.test/b.m3u8", player.mediaCalls.last().first)
    }

    @Test
    fun pausedStream_doesNotAutoStartBackupAndMuteSurvivesFailover() = runTest {
        settings.setValue("channel_backup_urls:a", "https://backup.test/one.m3u8")
        val session = session()
        session.play("a", queue, PlaybackSurface.PHONE)
        session.pause()
        player.mutableState.value = PlaybackState.Error("late failure")
        assertEquals(1, player.mediaCalls.size)
        session.retry()
        player.setMuted(true)
        player.mutableState.value = PlaybackState.Error("failure")
        assertEquals("https://backup.test/one.m3u8", player.mediaCalls.last().first)
        assertTrue(player.isMuted())
    }

    @Test
    fun afterManualBackups_triesSameNameChannelsInSamePlaylistOnly() = runTest {
        settings.setValue("channel_backup_urls:a", "https://backup.test/one.m3u8")
        val session = session()
        session.play("a", queue, PlaybackSurface.PHONE)
        player.mutableState.value = PlaybackState.Error("unavailable")
        assertEquals("https://backup.test/one.m3u8", player.mediaCalls.last().first)
        player.mutableState.value = PlaybackState.Error("unavailable")
        assertEquals("https://example.test/a2.m3u8", player.mediaCalls.last().first)
        player.mutableState.value = PlaybackState.Error("unavailable")
        assertEquals("https://example.test/a3.m3u8", player.mediaCalls.last().first)
        player.mutableState.value = PlaybackState.Error("unavailable")
        assertEquals(4, player.mediaCalls.size) // never zz (p2)
        assertTrue(session.state.value is PlaybackState.Error)
        assertEquals("a", session.current.value?.id)
        assertEquals(1, analytics.events.count { it.first == AnalyticsEvents.CHANNEL_PLAY_FAILED })
        assertTrue(analytics.events.none { (_, params) -> params.values.any { "example.test" in it || "backup.test" in it } })
    }

    @Test
    fun hiddenSameNameChannel_isSkipped() = runTest {
        health.record(mapOf("a2" to false), 0)
        val session = session(health = health)
        session.play("a", queue, PlaybackSurface.PHONE)
        player.mutableState.value = PlaybackState.Error("unavailable")
        assertEquals("https://example.test/a3.m3u8", player.mediaCalls.last().first)
    }

    @Test
    fun fastErrorBeforeLookup_stillTriesAutomaticCandidate() = runTest {
        val gate = CompletableDeferred<Unit>()
        val session = session(source = gated(gate))
        session.play("a", queue, PlaybackSurface.PHONE)
        player.mutableState.value = PlaybackState.Error("unavailable")
        assertEquals(PlaybackState.Buffering, session.state.value)
        assertEquals(1, player.mediaCalls.size)
        gate.complete(Unit)
        runCurrent()
        assertEquals("https://example.test/a2.m3u8", player.mediaCalls.last().first)
        assertEquals("a", session.current.value?.id)
    }

    @Test
    fun heldError_withNoAutomaticCandidate_isShownAndTrackedOnce() = runTest {
        val gate = CompletableDeferred<Unit>()
        val session = session(source = gated(gate))
        session.play("b", queue, PlaybackSurface.PHONE)
        player.mutableState.value = PlaybackState.Error("unavailable")
        assertEquals(PlaybackState.Buffering, session.state.value)
        assertTrue(analytics.events.none { it.first == AnalyticsEvents.CHANNEL_PLAY_FAILED })
        gate.complete(Unit)
        runCurrent()
        assertTrue(session.state.value is PlaybackState.Error)
        assertEquals(1, player.mediaCalls.size)
        assertEquals(1, analytics.events.count { it.first == AnalyticsEvents.CHANNEL_PLAY_FAILED })
    }

    @Test
    fun codecErrorOnAutomaticCandidate_triesCompatibilityOnceThenNext() = runTest {
        val natives = mutableListOf<FakeStreamPlayer>()
        val compats = mutableListOf<FakeStreamPlayer>()
        val wrapper = SwitchingStreamPlayer(
            { FakeStreamPlayer().also { natives += it } },
            { FakeStreamPlayer().also { compats += it } },
            testScope(),
        )
        val session = session(createPlayer = { wrapper })
        session.play("a", queue, PlaybackSurface.PHONE)
        repeat(10) {
            val current = if (wrapper.usingCompatibilityEngine) compats.last() else natives.last()
            if (session.state.value !is PlaybackState.Error) current.fail(PlaybackErrorKind.Codec)
        }
        assertEquals(
            listOf("a", "a", "a2", "a2", "a3", "a3").map { "https://example.test/$it.m3u8" },
            natives.zip(compats).flatMap { (n, c) -> n.mediaCalls + c.mediaCalls }.map { it.first },
        )
        assertTrue(session.state.value is PlaybackState.Error)
        assertEquals(3, analytics.events.count { it.first == AnalyticsEvents.PLAYBACK_ENGINE_AUTO_SWITCHED })
        assertEquals(1, analytics.events.count { it.first == AnalyticsEvents.CHANNEL_PLAY_FAILED })
    }

    @Test
    fun channelChangeDuringLookup_doesNotAppendOldCandidates() = runTest {
        val gate = CompletableDeferred<Unit>()
        val session = session(source = gated(gate))
        session.play("a", queue, PlaybackSurface.PHONE)
        session.next()
        gate.complete(Unit)
        runCurrent()
        player.mutableState.value = PlaybackState.Error("unavailable")
        assertTrue(session.state.value is PlaybackState.Error)
        assertEquals("b", session.current.value?.id)
        assertTrue(player.mediaCalls.none { "a2" in it.first || "a3" in it.first })
    }

    @Test
    fun heldErrorThenChannelChange_neverStartsOldAutomaticCandidate() = runTest {
        val gate = CompletableDeferred<Unit>()
        val session = session(source = gated(gate))
        session.play("a", queue, PlaybackSurface.PHONE)
        player.mutableState.value = PlaybackState.Error("unavailable")
        session.next()
        gate.complete(Unit)
        runCurrent()
        assertEquals("b", session.current.value?.id)
        assertEquals("https://example.test/b.m3u8", player.mediaCalls.last().first)
        assertTrue(player.mediaCalls.none { "a2" in it.first || "a3" in it.first })
    }

    @Test
    fun stopWhileErrorHeld_staysIdle() = runTest {
        val gate = CompletableDeferred<Unit>()
        val session = session(source = gated(gate))
        session.play("a", queue, PlaybackSurface.PHONE)
        val first = player
        player.mutableState.value = PlaybackState.Error("unavailable")
        session.stop()
        gate.complete(Unit)
        runCurrent()
        assertEquals(PlaybackState.Idle, session.state.value)
        assertEquals(1, first.mediaCalls.size)
        assertTrue(analytics.events.none { it.first == AnalyticsEvents.CHANNEL_PLAY_FAILED })
    }

    @Test
    fun pauseWhileErrorHeld_doesNotStartAutomaticCandidate() = runTest {
        val gate = CompletableDeferred<Unit>()
        val session = session(source = gated(gate))
        session.play("a", queue, PlaybackSurface.PHONE)
        player.mutableState.value = PlaybackState.Error("unavailable")
        session.pause()
        gate.complete(Unit)
        runCurrent()
        assertEquals(1, player.mediaCalls.size)
        assertEquals(PlaybackState.Paused, session.state.value)
    }


    private fun slowLookup() = object : PlaylistRepository by repository {
        override suspend fun getChannel(id: String): Channel? {
            delay(1_000)
            return repository.getChannel(id)
        }
    }

    @Test
    fun play_leavesIdleBeforeAnyMediaIsSet() = runTest {
        val session = session(slowLookup())
        assertTrue(session.playbackIdle.first())
        session.play("a", queue, PlaybackSurface.PHONE)
        assertTrue(players.isEmpty() || player.mediaCalls.isEmpty())
        assertFalse(session.playbackIdle.first())
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(1, player.mediaCalls.size)
        assertFalse(session.playbackIdle.first())
        session.stop()
        assertTrue(session.playbackIdle.first())
    }

    @Test
    fun playExternal_leavesIdleUntilStopped() = runTest {
        val session = session()
        session.play("a", queue, PlaybackSurface.PHONE)
        session.stop()
        assertTrue(session.playbackIdle.first())
        session.playExternal("Movie", "https://cast.test/movie.m3u8")
        assertFalse(session.playbackIdle.first())
        session.stop()
        assertTrue(session.playbackIdle.first())
    }

    @Test
    fun playOfMissingChannel_withNothingLoaded_returnsToIdle() = runTest {
        val session = session(slowLookup())
        session.play("gone", queue, PlaybackSurface.PHONE)
        assertFalse(session.playbackIdle.first())
        advanceTimeBy(1_000)
        runCurrent()
        assertTrue(session.playbackIdle.first())
    }
}
