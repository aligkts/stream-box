package com.alicious.streambox.player

import com.alicious.streambox.analytics.AnalyticsEvents
import com.alicious.streambox.domain.model.Channel
import com.alicious.streambox.domain.model.Playlist
import com.alicious.streambox.domain.model.SourceType
import com.alicious.streambox.fakes.FakePlaylistRepository
import com.alicious.streambox.fakes.FakeSettingsRepository
import com.alicious.streambox.fakes.FakeStreamPlayer
import com.alicious.streambox.fakes.RecordingAnalytics
import com.alicious.streambox.domain.library.isPlayingServerItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ServerPlaybackTest {

    private class RecordingReporter : ServerProgressReporter {
        val calls = mutableListOf<String>()
        override fun started(entry: ServerEntry, positionMillis: Long) { calls += "started:${entry.itemId}:$positionMillis" }
        override fun progress(entry: ServerEntry, positionMillis: Long, paused: Boolean) {
            calls += "progress:${entry.itemId}:$positionMillis:$paused"
        }
        override fun stopped(entry: ServerEntry, positionMillis: Long) { calls += "stopped:${entry.itemId}:$positionMillis" }
    }

    private class ThrowingReporter : ServerProgressReporter {
        override fun started(entry: ServerEntry, positionMillis: Long) = error("down")
        override fun progress(entry: ServerEntry, positionMillis: Long, paused: Boolean) = error("down")
        override fun stopped(entry: ServerEntry, positionMillis: Long) = error("down")
    }

    private val players = mutableListOf<FakeStreamPlayer>()
    private val natives = mutableListOf<FakeStreamPlayer>()
    private val compats = mutableListOf<FakeStreamPlayer>()
    private val channels = FakePlaylistRepository(
        playlists = listOf(Playlist(id = "p", name = "P", sourceType = SourceType.M3U, createdAt = 0, updatedAt = 0)),
        channels = listOf(Channel(id = "c", playlistId = "p", name = "C", streamUrl = "https://example.test/c.m3u8")),
    )
    private val analytics = RecordingAnalytics()
    private val reporter = RecordingReporter()

    private fun entry(n: Int, startMillis: Long = 60_000, durationMillis: Long = 7_200_000) = ServerEntry(
        playlistId = "srv",
        itemId = "item$n",
        title = "Episode $n",
        startMillis = startMillis,
        durationMillis = durationMillis,
        playSessionId = "psid$n",
        candidates = listOf(
            "http://127.0.0.1:8096/Videos/item$n/stream?static=true&ApiKey=secret-token",
            "http://127.0.0.1:8096/Videos/item$n/master.m3u8?PlaySessionId=psid$n&ApiKey=secret-token",
        ),
    )

    private fun TestScope.testScope() = CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler))

    private fun TestScope.session(
        progress: ServerProgressReporter? = reporter,
        createPlayer: () -> StreamPlayer = { FakeStreamPlayer().also { players += it } },
    ) = PlaybackSession(
        createPlayer = createPlayer,
        repository = channels,
        settingsRepository = FakeSettingsRepository(),
        analytics = analytics,
        scope = testScope(),
        serverProgress = progress,
    )

    private fun TestScope.wrapper() = SwitchingStreamPlayer(
        { FakeStreamPlayer().also { natives += it } },
        { FakeStreamPlayer().also { compats += it } },
        testScope(),
    )

    private val player get() = players.last()

    private class DurationReporter : ServerProgressReporter {
        val durations = mutableListOf<String>()
        override fun started(entry: ServerEntry, positionMillis: Long) { durations += "started:${entry.durationMillis}" }
        override fun progress(entry: ServerEntry, positionMillis: Long, paused: Boolean) {
            durations += "progress:${entry.durationMillis}"
        }
        override fun stopped(entry: ServerEntry, positionMillis: Long) { durations += "stopped:${entry.durationMillis}" }
    }

    @Test fun reportsPlayerDurationWhenEntryHasNone() = runTest {
        val durations = DurationReporter()
        val session = session(progress = durations)
        session.playServerItem(listOf(entry(1, startMillis = 0, durationMillis = 0)), 0, PlaybackSurface.PHONE)
        player.duration = 7_200_000
        player.play()
        player.position = 70_000
        advanceTimeBy(10_001)
        runCurrent()
        session.stop()
        assertEquals(listOf("started:7200000", "progress:7200000", "stopped:7200000"), durations.durations)
    }

    @Test fun entryDurationKeptWhenPlayerKnowsNone() = runTest {
        val durations = DurationReporter()
        val session = session(progress = durations)
        session.playServerItem(listOf(entry(1, durationMillis = 600_000)), 0, PlaybackSurface.PHONE)
        player.duration = null
        player.play()
        session.stop()
        assertEquals(listOf("started:600000", "stopped:600000"), durations.durations)
    }

    @Test fun resumesFromServerPosition() = runTest {
        val session = session()
        val e = entry(1, startMillis = 60_000, durationMillis = 7_200_000)
        session.playServerItem(listOf(e), 0, PlaybackSurface.PHONE)
        assertEquals(e.candidates[0], player.mediaCalls.single().first)
        assertTrue(player.seeks.isEmpty()) // not before the item is ready
        player.mutableState.value = PlaybackState.Ready
        assertEquals(listOf(60_000L), player.seeks)
    }

    @Test fun nearEndStartsFromBeginning() = runTest {
        val session = session()
        session.playServerItem(listOf(entry(1, startMillis = 7_195_000, durationMillis = 7_200_000)), 0, PlaybackSurface.PHONE)
        player.play()
        assertTrue(player.seeks.isEmpty())
        session.playServerItem(listOf(entry(2, startMillis = 3_000)), 0, PlaybackSurface.PHONE)
        player.play()
        assertTrue(player.seeks.isEmpty())
    }

    @Test fun fallsBackToTranscodeAfterCompatibility() = runTest {
        val wrapper = wrapper()
        val session = session(createPlayer = { wrapper })
        val e = entry(1)
        session.playServerItem(listOf(e), 0, PlaybackSurface.PHONE)
        natives.single().fail(PlaybackErrorKind.Codec)
        assertTrue(wrapper.usingCompatibilityEngine)
        assertEquals(e.candidates[0], compats.single().mediaCalls.single().first)
        compats.single().fail(PlaybackErrorKind.Codec)
        assertFalse(wrapper.usingCompatibilityEngine)
        assertEquals(e.candidates[1], natives.last().mediaCalls.last().first)
        assertEquals(PlaybackState.Buffering, session.state.value)
        natives.last().fail(PlaybackErrorKind.Codec)
        assertTrue(session.state.value is PlaybackState.Error)
        assertEquals(1, compats.size) // the transcode stream is not retried on the compatibility engine
    }

    @Test fun transcodeFallbackResumesAtLastKnownPosition() = runTest {
        val session = session()
        val e = entry(1)
        session.playServerItem(listOf(e), 0, PlaybackSurface.PHONE)
        player.play()
        player.position = 90_000
        advanceTimeBy(10_001)
        runCurrent()
        player.position = 0 // a failing engine may read 0
        player.fail(PlaybackErrorKind.Network)
        assertEquals(e.candidates[1], player.mediaCalls.last().first)
        player.play()
        assertEquals(90_000L, player.seeks.last())
    }

    @Test fun stoppedAfterErrorReportsLastGoodPosition() = runTest {
        val session = session()
        val e = entry(1)
        session.playServerItem(listOf(e), 0, PlaybackSurface.PHONE)
        player.play()
        player.position = 90_000
        advanceTimeBy(10_001)
        runCurrent()
        player.position = 0
        player.fail(PlaybackErrorKind.Network) // direct fails: transcode resumes at 90_000
        player.play()
        assertEquals(90_000L, player.seeks.last())
        player.position = 0 // a failing engine may read 0
        player.fail(PlaybackErrorKind.Network) // transcode fails: shown
        assertTrue(session.state.value is PlaybackState.Error)
        session.stop()
        assertEquals("stopped:item1:90000", reporter.calls.last())
    }

    @Test fun noProgressTicksAfterEnded() = runTest {
        val session = session()
        session.playServerItem(listOf(entry(1)), 0, PlaybackSurface.PHONE)
        player.play()
        player.position = 7_200_000
        player.end()
        val before = reporter.calls.toList()
        advanceTimeBy(30_001)
        runCurrent()
        assertEquals(before, reporter.calls)
    }

    @Test fun compatibilitySwitchResumesOnCompatibilityEngineThenCarriesToTranscode() = runTest {
        val wrapper = wrapper()
        val session = session(createPlayer = { wrapper })
        val e = entry(1)
        session.playServerItem(listOf(e), 0, PlaybackSurface.PHONE)
        natives.single().play()
        assertEquals(listOf(60_000L), natives.single().seeks)
        natives.single().position = 90_000
        advanceTimeBy(10_001)
        runCurrent()
        natives.single().position = 0 // the failing engine reads 0
        natives.single().fail(PlaybackErrorKind.Codec)
        assertTrue(wrapper.usingCompatibilityEngine)
        val compat = compats.single()
        // Compatibility fails before Ready: the pending spot carries to the transcode stream.
        compat.fail(PlaybackErrorKind.Codec)
        assertTrue(compat.seeks.isEmpty())
        val transcode = natives.last()
        assertEquals(e.candidates[1], transcode.mediaCalls.single().first)
        transcode.play()
        assertEquals(listOf(90_000L), transcode.seeks)
    }

    @Test fun compatibilitySwitchSeeksOnCompatibilityEngine() = runTest {
        val wrapper = wrapper()
        val session = session(createPlayer = { wrapper })
        session.playServerItem(listOf(entry(1)), 0, PlaybackSurface.PHONE)
        natives.single().play()
        natives.single().position = 90_000
        advanceTimeBy(10_001)
        runCurrent()
        natives.single().position = 0
        natives.single().fail(PlaybackErrorKind.Codec)
        val compat = compats.single()
        compat.play()
        assertEquals(listOf(90_000L), compat.seeks)
        assertEquals(listOf(60_000L), natives.single().seeks) // nothing landed on the leaving engine
        assertEquals(1, reporter.calls.count { it.startsWith("started") })
    }

    @Test fun nextFollowsEpisodeOrder() = runTest {
        val session = session()
        val entries = listOf(entry(1), entry(2), entry(3))
        session.playServerItem(entries, 0, PlaybackSurface.PHONE)
        assertFalse(session.hasPrevious.value)
        assertTrue(session.hasNext.value)
        session.next()
        assertEquals(entries[1].candidates[0], player.mediaCalls.last().first)
        assertEquals("item2", session.external.value?.serverItemId)
        assertTrue(session.hasPrevious.value)
        assertTrue(session.hasNext.value)
        session.next()
        assertEquals("item3", session.external.value?.serverItemId)
        assertFalse(session.hasNext.value)
        session.next() // nothing after the last entry
        assertEquals("item3", session.external.value?.serverItemId)
        session.previous()
        assertEquals("item2", session.external.value?.serverItemId)
    }

    @Test fun reportsStartProgressAndStop() = runTest {
        val session = session()
        session.playServerItem(listOf(entry(1)), 0, PlaybackSurface.PHONE)
        player.play()
        assertEquals(listOf("started:item1:60000"), reporter.calls)
        player.position = 70_000
        advanceTimeBy(10_001)
        runCurrent()
        assertEquals("progress:item1:70000:false", reporter.calls.last())
        player.position = 71_000
        session.pause()
        assertEquals("progress:item1:71000:true", reporter.calls.last())
        player.position = 72_000
        session.stop()
        assertEquals("stopped:item1:72000", reporter.calls.last())
        assertEquals(1, reporter.calls.count { it.startsWith("started") })
        advanceTimeBy(30_000)
        runCurrent()
        assertEquals("stopped:item1:72000", reporter.calls.last()) // nothing after stop
    }

    @Test fun playingAChannelReportsStopped() = runTest {
        val session = session()
        session.playServerItem(listOf(entry(1)), 0, PlaybackSurface.PHONE)
        player.play()
        player.position = 80_000
        session.play("c", listOf("c"), PlaybackSurface.PHONE)
        runCurrent()
        assertEquals("stopped:item1:80000", reporter.calls.last())
        assertEquals("c", session.current.value?.id)
        assertNull(session.external.value)
        advanceTimeBy(30_000)
        runCurrent()
        assertEquals("stopped:item1:80000", reporter.calls.last())
    }

    @Test fun reporterFailureDoesNotStopPlayback() = runTest {
        val session = session(progress = ThrowingReporter())
        session.playServerItem(listOf(entry(1), entry(2)), 0, PlaybackSurface.PHONE)
        player.play()
        advanceTimeBy(10_001)
        runCurrent()
        assertEquals(PlaybackState.Playing, session.state.value)
        session.pause()
        session.resume()
        assertEquals(PlaybackState.Playing, session.state.value)
        session.next()
        player.play()
        assertEquals(PlaybackState.Playing, session.state.value)
        assertEquals("item2", session.external.value?.serverItemId)
    }

    @Test fun externalCarriesServerItemId() = runTest {
        val session = session()
        session.playServerItem(listOf(entry(1)), 0, PlaybackSurface.CAR)
        assertEquals("item1", session.external.value?.serverItemId)
        assertNull(session.external.value?.localVideoId)
        assertEquals("Episode 1", session.external.value?.title)
        assertNull(session.current.value)
        player.play()
        // Not a cast: no cast analytics.
        assertTrue(analytics.events.none { it.first == AnalyticsEvents.CAST_PLAY_SUCCEEDED || it.first == AnalyticsEvents.CAST_PLAY_FAILED })
    }

    @Test fun newPlayRequestResetsSubtitles() = runTest {
        val en = SubtitleTrack("a:0", "English", "en")
        val tr = SubtitleTrack("a:2", "Turkish", "tr")
        val session = session()
        session.playServerItem(listOf(entry(1), entry(2)), 0, PlaybackSurface.PHONE)
        player.subtitleTracksFlow.value = listOf(en, tr)
        session.selectSubtitle("a:2")
        assertEquals("a:2", session.selectedSubtitleId.value)
        session.next()
        player.selectedSubtitleFlow.value = null
        assertEquals(listOf<String?>("a:2"), player.subtitleSelections)
        assertNull(session.selectedSubtitleId.value)
    }

    @Test fun entryToStringHidesCandidates() {
        val text = entry(1).toString()
        assertFalse(text.contains("secret-token"))
        assertFalse(text.contains("http"))
        assertTrue(text.contains("item1"))
    }

    @Test fun recoveryPolicyForServerItems() {
        fun input(candidateIndex: Int, onCompatibility: Boolean = false) = RecoveryInput(
            kind = PlaybackErrorKind.Codec,
            onCompatibility = onCompatibility,
            compatibilityChosenAutomatically = onCompatibility,
            compatibilityAvailable = true,
            media = RecoveryMedia.ServerItem,
            candidateIndex = candidateIndex,
            candidateCount = 2,
            externalVideoRouteActive = false,
        )
        assertEquals(RecoveryStep.SwitchToCompatibility, nextRecoveryStep(input(0)))
        assertEquals(RecoveryStep.NextCandidate, nextRecoveryStep(input(0, onCompatibility = true)))
        assertEquals(RecoveryStep.GiveUp, nextRecoveryStep(input(1)))
    }

    /** AVPlayer reports the end of an item as Paused, not Ended. */
    private fun FakeStreamPlayer.finishAsPaused(durationMillis: Long) {
        duration = durationMillis
        position = durationMillis
        pause()
    }

    @Test fun finishedServerItemResumeSeeksToZero() = runTest {
        val session = session()
        session.playServerItem(listOf(entry(1, startMillis = 60_000, durationMillis = 600_000)), 0, PlaybackSurface.PHONE)
        player.play()
        player.finishAsPaused(600_000)
        assertTrue(session.isLocalVideoFinished())
        session.resume()
        assertEquals(0L, player.seeks.last())
        assertEquals(PlaybackState.Playing, session.state.value)
    }

    @Test fun finishedServerItemIsNotAdoptedAndRestartsFromZero() = runTest {
        val session = session()
        val e = entry(1, startMillis = 60_000, durationMillis = 600_000)
        session.playServerItem(listOf(e), 0, PlaybackSurface.PHONE)
        player.play()
        assertTrue(session.isPlayingServerItem("srv", "item1"))
        player.finishAsPaused(600_000)
        assertFalse(session.isPlayingServerItem("srv", "item1")) // a re-tap starts it fresh instead of adopting it

        // The list may still hold the old resume spot; the finished item starts from the beginning.
        val seeksBefore = player.seeks.size
        session.playServerItem(listOf(e), 0, PlaybackSurface.PHONE)
        assertEquals(2, player.mediaCalls.size)
        player.mutableState.value = PlaybackState.Ready
        assertEquals(seeksBefore, player.seeks.size)
    }

    @Test fun finishedItemOfAnotherPlaylistWithTheSameIdResumesAtItsOwnSpot() = runTest {
        val session = session()
        session.playServerItem(listOf(entry(1, startMillis = 60_000, durationMillis = 600_000)), 0, PlaybackSurface.PHONE)
        player.play()
        player.finishAsPaused(600_000)

        assertFalse(session.isPlayingServerItem("other", "item1"))
        // Same item id, other playlist: not "the item that just ended", so its own resume spot applies.
        val other = entry(1, startMillis = 90_000, durationMillis = 600_000).copy(playlistId = "other")
        session.playServerItem(listOf(other), 0, PlaybackSurface.PHONE)
        assertEquals("other", session.currentServerPlaylistId)
        player.mutableState.value = PlaybackState.Ready
        assertEquals(90_000L, player.seeks.last())
    }

    @Test fun pausedServerItemMidwayIsStillAdopted() = runTest {
        val session = session()
        session.playServerItem(listOf(entry(1, durationMillis = 600_000)), 0, PlaybackSurface.PHONE)
        player.play()
        player.duration = 600_000
        player.position = 300_000
        player.pause()
        assertFalse(session.isLocalVideoFinished())
        assertTrue(session.isPlayingServerItem("srv", "item1"))
        assertFalse(session.isPlayingServerItem("other", "item1")) // same id from another source is not adopted
    }
}
