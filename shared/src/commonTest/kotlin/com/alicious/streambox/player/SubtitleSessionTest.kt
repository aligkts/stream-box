package com.alicious.streambox.player

import com.alicious.streambox.domain.model.Channel
import com.alicious.streambox.domain.model.LocalVideo
import com.alicious.streambox.domain.model.Playlist
import com.alicious.streambox.domain.model.SourceType
import com.alicious.streambox.fakes.FakeLocalVideoRepository
import com.alicious.streambox.fakes.FakePlaylistRepository
import com.alicious.streambox.fakes.FakeSettingsRepository
import com.alicious.streambox.fakes.FakeStreamPlayer
import com.alicious.streambox.fakes.RecordingAnalytics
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
class SubtitleSessionTest {
    private val en = SubtitleTrack("a:0", "English", "en")
    private val tr = SubtitleTrack("a:2", "Turkish", "tr")
    private val vlcEn = SubtitleTrack("vlc:3", "English", "en")
    private val vlcTr = SubtitleTrack("vlc:4", "Turkish", "tr")
    private val externalTrack = SubtitleTrack(EXTERNAL_SUBTITLE_ID, "Subtitle file", null, isExternal = true)
    private val srt = "1\n00:00:01,000 --> 00:00:02,000\nHello\n"

    private val players = mutableListOf<FakeStreamPlayer>()
    private val natives = mutableListOf<FakeStreamPlayer>()
    private val compats = mutableListOf<FakeStreamPlayer>()
    private val settings = FakeSettingsRepository()
    private val analytics = RecordingAnalytics()
    private val channels = FakePlaylistRepository(
        playlists = listOf(Playlist(id = "p", name = "P", sourceType = SourceType.M3U, createdAt = 0, updatedAt = 0)),
        channels = listOf(
            Channel(id = "c", playlistId = "p", name = "C", streamUrl = "https://media.test/c"),
            Channel(id = "d", playlistId = "p", name = "D", streamUrl = "https://media.test/d"),
        ),
    )
    private val videos = FakeLocalVideoRepository(
        listOf(
            LocalVideo("v1", "Film", "v1.mov", durationMillis = 600_000, positionMillis = 0, sizeBytes = 1, addedAt = 0, subtitleFileName = "v1.srt"),
            LocalVideo("v2", "Other", "v2.mov", durationMillis = 600_000, positionMillis = 0, sizeBytes = 1, addedAt = 0),
        ),
    )

    private fun TestScope.testScope() = CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler))

    private fun TestScope.wrapper() = SwitchingStreamPlayer(
        { FakeStreamPlayer().also { natives += it } },
        { FakeStreamPlayer().also { compats += it } },
        testScope(),
    )

    private fun TestScope.session(
        createPlayer: () -> StreamPlayer = { FakeStreamPlayer().also { players += it } },
        subtitleText: (String) -> String? = { if (it == "v1.srt") srt else null },
    ) = PlaybackSession(
        createPlayer = createPlayer,
        repository = channels,
        settingsRepository = settings,
        analytics = analytics,
        scope = testScope(),
        localVideos = videos,
        localVideoUrl = { "file:///videos/$it" },
        positionSaveIntervalMillis = 60_000,
        localSubtitleText = subtitleText,
        subtitleDispatcher = UnconfinedTestDispatcher(testScheduler),
    )

    private val player get() = players.last()

    @Test fun liveCaptionsExcludeSubtitlesAndStopOnPauseSeekAndMediaChange() = runTest {
        var token = ""
        LiveCaptionPlatform.start = { _, value -> token = value }
        LiveCaptionPlatform.stop = {}
        try {
            val session = session()
            session.playLocalVideo("v1", PlaybackSurface.PHONE)
            player.play()
            assertTrue(session.startLiveCaptions("en-US"))
            assertNull(session.selectedSubtitleId.value)
            session.reportLiveCaptions(token, LiveCaptionStatus.Running, "Words")
            assertEquals("Words", session.subtitleCue.value)
            session.pause()
            session.reportLiveCaptions(token, LiveCaptionStatus.Running, "Stale")
            assertNull(session.subtitleCue.value)
            player.play()
            session.startLiveCaptions("en-US")
            session.seekWithCaptionsReset(1000)
            assertFalse(session.liveCaptionState.value.active)
            session.startLiveCaptions("en-US")
            session.selectSubtitle(EXTERNAL_SUBTITLE_ID)
            assertFalse(session.liveCaptionState.value.active)
            session.startLiveCaptions("en-US")
            session.playLocalVideo("v2", PlaybackSurface.PHONE)
            assertFalse(session.liveCaptionState.value.active)
        } finally { LiveCaptionPlatform.start = null; LiveCaptionPlatform.stop = null }
    }

    @Test fun carCaptionCaptureRequiresGateAndStopsWhenGateCloses() = runTest {
        LiveCaptionPlatform.start = { _, _ -> }
        LiveCaptionPlatform.stop = {}
        try {
            val session = session()
            session.playLocalVideo("v2", PlaybackSurface.PHONE)
            player.play()
            session.carConnected = true
            assertFalse(session.startLiveCaptions("en-US"))
            session.carVideoAllowedForCaptions = true
            assertTrue(session.startLiveCaptions("en-US"))
            session.carVideoAllowedForCaptions = false
            assertFalse(session.liveCaptionState.value.active)
            session.watchOnPhone = true
            assertTrue(session.startLiveCaptions("en-US"))
            session.watchOnPhone = false
            assertFalse(session.liveCaptionState.value.active)
        } finally { LiveCaptionPlatform.start = null; LiveCaptionPlatform.stop = null }
    }

    @Test fun embeddedTracksAreExposedAndSelectionIsForwarded() = runTest {
        val session = session()
        session.play("c", listOf("c"), PlaybackSurface.PHONE)
        player.subtitleTracksFlow.value = listOf(en, tr)
        assertEquals(listOf(en, tr), session.subtitleTracks.value)
        assertTrue(player.subtitleSelections.isEmpty()) // no intent: engine default is left alone
        session.selectSubtitle("a:2")
        assertEquals(listOf<String?>("a:2"), player.subtitleSelections)
        assertEquals("a:2", session.selectedSubtitleId.value)
    }

    @Test fun selectionSurvivesAutomaticEngineSwitchByLanguage() = runTest {
        val wrapper = wrapper()
        val session = session(createPlayer = { wrapper })
        session.play("c", listOf("c"), PlaybackSurface.PHONE)
        natives.single().subtitleTracksFlow.value = listOf(en, tr)
        session.selectSubtitle("a:2")
        assertEquals(listOf<String?>("a:2"), natives.single().subtitleSelections)
        natives.single().fail(PlaybackErrorKind.Codec)
        assertTrue(wrapper.usingCompatibilityEngine)
        val compat = compats.single()
        compat.subtitleTracksFlow.value = listOf(vlcEn, vlcTr)
        compat.selectedSubtitleFlow.value = "vlc:3"
        assertEquals("vlc:4", compat.subtitleSelections.last())
        assertEquals("vlc:4", session.selectedSubtitleId.value)
        assertEquals(listOf(vlcEn, vlcTr), session.subtitleTracks.value)
    }

    @Test fun offSurvivesEngineSwitch() = runTest {
        val wrapper = wrapper()
        val session = session(createPlayer = { wrapper })
        session.play("c", listOf("c"), PlaybackSurface.PHONE)
        natives.single().subtitleTracksFlow.value = listOf(en, tr)
        natives.single().selectedSubtitleFlow.value = "a:0"
        session.selectSubtitle(null)
        assertEquals(listOf<String?>(null), natives.single().subtitleSelections)
        natives.single().fail(PlaybackErrorKind.Codec)
        val compat = compats.single()
        compat.subtitleTracksFlow.value = listOf(vlcEn, vlcTr)
        compat.selectedSubtitleFlow.value = "vlc:3"
        assertNull(compat.subtitleSelections.last())
        assertNull(session.selectedSubtitleId.value)
    }

    @Test fun backupCandidateKeepsSelection() = runTest {
        BackupStreams(settings).save("c", "https://media.test/c-backup")
        val session = session()
        session.play("c", listOf("c"), PlaybackSurface.PHONE)
        player.subtitleTracksFlow.value = listOf(en, tr)
        session.selectSubtitle("a:2")
        player.fail(PlaybackErrorKind.Network)
        assertEquals(2, player.mediaCalls.size)
        player.selectedSubtitleFlow.value = null // the backup stream reports its own default
        assertEquals(listOf<String?>("a:2", "a:2"), player.subtitleSelections)
    }

    @Test fun retryKeepsSelection() = runTest {
        val session = session()
        session.play("c", listOf("c"), PlaybackSurface.PHONE)
        player.subtitleTracksFlow.value = listOf(en, tr)
        session.selectSubtitle("a:2")
        player.fail(PlaybackErrorKind.Network)
        assertTrue(session.state.value is PlaybackState.Error)
        session.retry()
        assertEquals(2, player.mediaCalls.size)
        player.selectedSubtitleFlow.value = null
        assertEquals(listOf<String?>("a:2", "a:2"), player.subtitleSelections)
    }

    @Test fun newChannelResetsSelection() = runTest {
        val session = session()
        session.play("c", listOf("c", "d"), PlaybackSurface.PHONE)
        player.subtitleTracksFlow.value = listOf(en, tr)
        session.selectSubtitle("a:2")
        session.play("d", listOf("c", "d"), PlaybackSurface.PHONE)
        player.subtitleTracksFlow.value = emptyList()
        player.selectedSubtitleFlow.value = null
        player.subtitleTracksFlow.value = listOf(en, tr)
        assertEquals(listOf<String?>("a:2"), player.subtitleSelections)
        assertNull(session.selectedSubtitleId.value)
    }

    @Test fun nextChannelResetsSelection() = runTest {
        val session = session()
        session.play("c", listOf("c", "d"), PlaybackSurface.PHONE)
        player.subtitleTracksFlow.value = listOf(en, tr)
        session.selectSubtitle("a:2")
        session.next()
        assertEquals("d", session.current.value?.id)
        player.selectedSubtitleFlow.value = null
        assertEquals(listOf<String?>("a:2"), player.subtitleSelections)
        assertNull(session.selectedSubtitleId.value)
    }

    @Test fun localVideoWithSubtitleFileStartsWithExternalSelected() = runTest {
        val session = session()
        session.playLocalVideo("v1", PlaybackSurface.PHONE)
        player.play()
        assertEquals(externalTrack, session.subtitleTracks.value.last())
        assertEquals(EXTERNAL_SUBTITLE_ID, session.selectedSubtitleId.value)
        player.subtitleTracksFlow.value = listOf(en)
        player.selectedSubtitleFlow.value = "a:0"
        assertNull(player.subtitleSelections.last()) // no double text
        assertEquals(listOf(en, externalTrack), session.subtitleTracks.value)
        assertEquals(EXTERNAL_SUBTITLE_ID, session.selectedSubtitleId.value)
        player.position = 1_500
        advanceTimeBy(250)
        assertEquals("Hello", session.subtitleCue.value)
        player.position = 2_500
        advanceTimeBy(250)
        assertNull(session.subtitleCue.value)
    }

    @Test fun choosingEmbeddedHidesExternalCueAndBack() = runTest {
        val session = session()
        session.playLocalVideo("v1", PlaybackSurface.PHONE)
        player.play()
        player.subtitleTracksFlow.value = listOf(en)
        player.position = 1_500
        advanceTimeBy(250)
        assertEquals("Hello", session.subtitleCue.value)
        session.selectSubtitle("a:0")
        assertNull(session.subtitleCue.value)
        assertEquals("a:0", player.subtitleSelections.last())
        assertEquals("a:0", session.selectedSubtitleId.value)
        advanceTimeBy(250)
        assertNull(session.subtitleCue.value)
        session.selectSubtitle(EXTERNAL_SUBTITLE_ID)
        assertNull(player.subtitleSelections.last())
        assertEquals(EXTERNAL_SUBTITLE_ID, session.selectedSubtitleId.value)
        assertEquals("Hello", session.subtitleCue.value)
    }

    @Test fun cueFollowsSeekBackwards() = runTest {
        val session = session()
        session.playLocalVideo("v1", PlaybackSurface.PHONE)
        player.play()
        player.position = 1_500
        advanceTimeBy(250)
        assertEquals("Hello", session.subtitleCue.value)
        player.seekTo(0)
        advanceTimeBy(250)
        assertNull(session.subtitleCue.value)
        player.seekTo(1_200)
        advanceTimeBy(250)
        assertEquals("Hello", session.subtitleCue.value)
    }

    @Test fun noCueBeforeResumeSeek() = runTest {
        videos.videos.value = videos.videos.value.map { if (it.id == "v1") it.copy(positionMillis = 120_000) else it }
        val session = session(subtitleText = { "1\n00:00:00,000 --> 00:00:05,000\nEarly\n" })
        session.playLocalVideo("v1", PlaybackSurface.PHONE)
        player.position = 1_000 // still at the start: the resume seek waits for Ready
        advanceTimeBy(1_000)
        assertNull(session.subtitleCue.value)
        player.play()
        assertEquals(listOf(120_000L), player.seeks)
        advanceTimeBy(250)
        assertNull(session.subtitleCue.value)
    }

    @Test fun externalSelectionForcesEmbeddedOffAfterEngineSwitch() = runTest {
        val wrapper = wrapper()
        val session = session(createPlayer = { wrapper })
        session.playLocalVideo("v1", PlaybackSurface.PHONE)
        natives.single().fail(PlaybackErrorKind.Codec)
        assertTrue(wrapper.usingCompatibilityEngine)
        val compat = compats.single()
        compat.subtitleTracksFlow.value = listOf(vlcEn)
        compat.selectedSubtitleFlow.value = "vlc:3"
        assertNull(compat.subtitleSelections.last())
        assertEquals(listOf(vlcEn, externalTrack), session.subtitleTracks.value)
        assertEquals(EXTERNAL_SUBTITLE_ID, session.selectedSubtitleId.value)
        compat.play()
        compat.position = 1_500
        advanceTimeBy(250)
        assertEquals("Hello", session.subtitleCue.value)
    }

    @Test fun missingSubtitleFilePlaysWithoutExternalTrack() = runTest {
        val session = session(subtitleText = { null })
        session.playLocalVideo("v1", PlaybackSurface.PHONE)
        assertTrue(session.subtitleTracks.value.none { it.isExternal })
        assertNull(session.selectedSubtitleId.value)
        assertFalse(session.state.value is PlaybackState.Error)
        assertEquals(1, player.mediaCalls.size)
    }

    @Test fun unparsableSubtitleFilePlaysWithoutExternalTrack() = runTest {
        val session = session(subtitleText = { "not a subtitle" })
        session.playLocalVideo("v1", PlaybackSurface.PHONE)
        assertTrue(session.subtitleTracks.value.isEmpty())
        assertNull(session.selectedSubtitleId.value)
    }

    @Test fun reloadExternalSubtitlesSelectsNewFile() = runTest {
        val session = session(subtitleText = { if (it == "v2.srt") srt else null })
        session.playLocalVideo("v2", PlaybackSurface.PHONE)
        player.play()
        assertTrue(session.subtitleTracks.value.isEmpty())
        videos.videos.value = videos.videos.value.map { if (it.id == "v2") it.copy(subtitleFileName = "v2.srt") else it }
        session.reloadExternalSubtitles("v1") // not the loaded video: ignored
        assertTrue(session.subtitleTracks.value.isEmpty())
        session.reloadExternalSubtitles("v2")
        runCurrent()
        assertEquals(listOf(externalTrack), session.subtitleTracks.value)
        assertEquals(EXTERNAL_SUBTITLE_ID, session.selectedSubtitleId.value)
        player.position = 1_500
        advanceTimeBy(250)
        assertEquals("Hello", session.subtitleCue.value)
    }

    @Test fun reloadWithoutFileDropsExternalTrackAndTurnsOff() = runTest {
        val session = session()
        session.playLocalVideo("v1", PlaybackSurface.PHONE)
        player.play()
        player.position = 1_500
        advanceTimeBy(250)
        assertEquals("Hello", session.subtitleCue.value)
        videos.videos.value = videos.videos.value.map { if (it.id == "v1") it.copy(subtitleFileName = null) else it }
        session.reloadExternalSubtitles("v1")
        runCurrent()
        assertTrue(session.subtitleTracks.value.isEmpty())
        assertNull(session.selectedSubtitleId.value)
        assertNull(session.subtitleCue.value)
    }

    @Test fun otherVideoResetsExternalSubtitles() = runTest {
        val session = session()
        session.playLocalVideo("v1", PlaybackSurface.PHONE)
        player.play()
        player.position = 1_500
        advanceTimeBy(250)
        assertEquals("Hello", session.subtitleCue.value)
        session.playLocalVideo("v2", PlaybackSurface.PHONE)
        assertTrue(session.subtitleTracks.value.isEmpty())
        assertNull(session.selectedSubtitleId.value)
        assertNull(session.subtitleCue.value)
        advanceTimeBy(1_000)
        assertNull(session.subtitleCue.value)
    }

    @Test fun reloadFinishingAfterAChannelStartedIsDropped() = runTest {
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        var gated = false
        val repo = object : com.alicious.streambox.domain.repository.LocalVideoRepository by videos {
            override suspend fun get(id: String): LocalVideo? {
                if (gated) gate.await()
                return videos.get(id)
            }
        }
        val session = PlaybackSession(
            createPlayer = { FakeStreamPlayer().also { players += it } },
            repository = channels, settingsRepository = settings, analytics = analytics, scope = testScope(),
            localVideos = repo, localVideoUrl = { "file:///videos/$it" }, localSubtitleText = { srt },
            subtitleDispatcher = UnconfinedTestDispatcher(testScheduler),
        )
        session.playLocalVideo("v2", PlaybackSurface.PHONE)
        videos.videos.value = videos.videos.value.map { if (it.id == "v2") it.copy(subtitleFileName = "v2.srt") else it }
        gated = true
        session.reloadExternalSubtitles("v2")
        session.play("c", listOf("c"), PlaybackSurface.PHONE)
        assertEquals("c", session.current.value?.id)
        gate.complete(Unit)
        runCurrent()
        assertTrue(session.subtitleTracks.value.isEmpty())
        assertNull(session.selectedSubtitleId.value)
    }

    @Test fun stopClearsSubtitles() = runTest {
        val session = session()
        session.playLocalVideo("v1", PlaybackSurface.PHONE)
        player.play()
        player.subtitleTracksFlow.value = listOf(en)
        player.position = 1_500
        advanceTimeBy(250)
        assertEquals("Hello", session.subtitleCue.value)
        session.stop()
        assertTrue(session.subtitleTracks.value.isEmpty())
        assertNull(session.selectedSubtitleId.value)
        assertNull(session.subtitleCue.value)
        advanceTimeBy(1_000)
        assertNull(session.subtitleCue.value)
    }

    /** Answers every request by reporting [answer] instead, like an engine re-applying its automatic choice. */
    private class StubbornPlayer(val answer: String, val backend: FakeStreamPlayer = FakeStreamPlayer()) : StreamPlayer by backend {
        val calls = mutableListOf<String?>()
        override fun selectSubtitle(id: String?) {
            calls += id
            backend.selectedSubtitleFlow.value = null
            backend.selectedSubtitleFlow.value = answer
        }
    }

    @Test fun engineReapplyingItsOwnChoiceAfterOffIsNotAskedForever() = runTest {
        val stubborn = StubbornPlayer("a:0")
        val session = session(createPlayer = { stubborn })
        session.play("c", listOf("c"), PlaybackSurface.PHONE)
        stubborn.backend.subtitleTracksFlow.value = listOf(en, tr)
        stubborn.backend.selectedSubtitleFlow.value = "a:0"
        session.selectSubtitle(null)
        repeat(3) {
            stubborn.backend.selectedSubtitleFlow.value = null
            stubborn.backend.selectedSubtitleFlow.value = "a:0"
        }
        assertTrue(stubborn.calls.size <= 2, "${stubborn.calls.size} calls")
    }

    @Test fun engineEchoingAnotherIdIsNotAskedForever() = runTest {
        val stubborn = StubbornPlayer("a:0")
        val session = session(createPlayer = { stubborn })
        session.play("c", listOf("c"), PlaybackSurface.PHONE)
        val sdh = SubtitleTrack("a:1", "English SDH", "en")
        stubborn.backend.subtitleTracksFlow.value = listOf(en, sdh)
        session.selectSubtitle("a:1")
        repeat(3) {
            stubborn.backend.selectedSubtitleFlow.value = null
            stubborn.backend.selectedSubtitleFlow.value = "a:0"
        }
        assertTrue(stubborn.calls.size <= 2, "${stubborn.calls.size} calls")
        // A new track list (new stream) is reconciled again.
        stubborn.backend.subtitleTracksFlow.value = listOf(en, sdh, tr)
        assertEquals("a:1", stubborn.calls.last())
        assertTrue(stubborn.calls.size <= 3, "${stubborn.calls.size} calls")
    }

    @Test fun cueTickerStopsWhenExternalIsLeft() = runTest {
        val session = session()
        fun running() = backgroundScope.coroutineContext[kotlinx.coroutines.Job]!!.children.count { it.isActive }
        session.playLocalVideo("v1", PlaybackSurface.PHONE)
        player.play()
        player.subtitleTracksFlow.value = listOf(en)
        val withTicker = running()
        session.selectSubtitle("a:0")
        assertEquals(withTicker - 1, running())
        session.selectSubtitle(null)
        assertEquals(withTicker - 1, running())
        session.selectSubtitle(EXTERNAL_SUBTITLE_ID)
        assertEquals(withTicker, running())
        session.selectSubtitle(EXTERNAL_SUBTITLE_ID) // no second ticker
        assertEquals(withTicker, running())
        player.position = 1_500
        advanceTimeBy(250)
        assertEquals("Hello", session.subtitleCue.value)
    }

    @Test fun cueTickerDoesNotOutliveStopOrTheVideo() = runTest {
        val session = session()
        session.playLocalVideo("v1", PlaybackSurface.PHONE)
        player.play()
        advanceTimeBy(250)
        session.playLocalVideo("v2", PlaybackSurface.PHONE) // no subtitle file
        val afterSwitch = player.positionReads
        advanceTimeBy(1_000)
        assertEquals(afterSwitch, player.positionReads)
        session.playLocalVideo("v1", PlaybackSurface.PHONE)
        val first = player
        session.stop()
        val afterStop = first.positionReads
        advanceTimeBy(1_000)
        assertEquals(afterStop, first.positionReads)
    }
}
