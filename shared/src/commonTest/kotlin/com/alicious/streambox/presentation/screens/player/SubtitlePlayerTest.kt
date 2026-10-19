package com.alicious.streambox.presentation.screens.player

import androidx.lifecycle.ViewModelStore
import com.alicious.streambox.domain.model.Channel
import com.alicious.streambox.domain.model.LocalVideo
import com.alicious.streambox.fakes.FakeLocalVideoRepository
import com.alicious.streambox.fakes.FakePlaylistRepository
import com.alicious.streambox.fakes.FakeSettingsRepository
import com.alicious.streambox.fakes.FakeStreamPlayer
import com.alicious.streambox.fakes.RecordingAnalytics
import com.alicious.streambox.platform.LocalSubtitleImport
import com.alicious.streambox.platform.SubtitleImportOutcome
import com.alicious.streambox.platform.SubtitleImportResult
import com.alicious.streambox.player.EXTERNAL_SUBTITLE_ID
import com.alicious.streambox.player.PlaybackSession
import com.alicious.streambox.player.SubtitleTrack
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
class SubtitlePlayerTest {
    private val en = SubtitleTrack("a:0", "English", "en")
    private val tr = SubtitleTrack("a:2", "Turkish", "tr")
    private val srt = "1\n00:00:01,000 --> 00:00:02,000\nHello\n"
    private val channels = FakePlaylistRepository(channels = listOf(Channel("c", "p", name = "Channel", streamUrl = "https://example.test/c")))
    private val settings = FakeSettingsRepository()
    private val videos = FakeLocalVideoRepository(
        listOf(
            LocalVideo("v1", "Film", "v1.mov", 600_000, 0, 1, 0),
            LocalVideo("v2", "Subbed", "v2.mov", 600_000, 0, 1, 0, subtitleFileName = "v2.srt"),
        ),
    )
    private val files = mutableMapOf("v2.srt" to srt)
    private val engines = mutableListOf<FakeStreamPlayer>()
    private val engine get() = engines.last()

    private fun TestScope.session() = PlaybackSession(
        createPlayer = { FakeStreamPlayer().also { engines += it } },
        repository = channels,
        settingsRepository = settings,
        analytics = RecordingAnalytics(),
        scope = CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler)),
        localVideos = videos,
        localVideoUrl = { "file:///videos/$it" },
        positionSaveIntervalMillis = 60_000,
        localSubtitleText = { files[it] },
        subtitleDispatcher = UnconfinedTestDispatcher(testScheduler),
    )

    private fun runPlayer(block: suspend TestScope.(ViewModelStore) -> Unit) = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val store = ViewModelStore()
        try {
            block(store)
        } finally {
            store.clear()
            LocalSubtitleImport.pick = null
            Dispatchers.resetMain()
        }
    }

    private fun TestScope.model(store: ViewModelStore, channelId: String = "", videoId: String? = null): PlayerViewModel {
        val model = PlayerViewModel(channelId, channels, settings, session(), initialLocalVideoId = videoId, localVideos = videos)
        store.put("player", model)
        runCurrent()
        return model
    }

    @Test fun menuListsSessionTracksAndSelectionGoesToSession() = runPlayer { store ->
        val model = model(store, channelId = "c")
        engine.subtitleTracksFlow.value = listOf(en, tr)
        assertEquals(listOf(en, tr), model.ui.value.subtitleTracks)
        model.openSubtitleMenu()
        assertTrue(model.ui.value.subtitleMenuVisible)
        model.selectSubtitle("a:2")
        assertEquals(listOf<String?>("a:2"), engine.subtitleSelections)
        assertEquals("a:2", model.ui.value.selectedSubtitleId)
        assertFalse(model.ui.value.subtitleMenuVisible)
    }

    @Test fun cueReachesUiState() = runPlayer { store ->
        val model = model(store, videoId = "v2")
        engine.play()
        engine.position = 1_500
        advanceTimeBy(250)
        assertEquals("Hello", model.ui.value.subtitleCue)
        assertEquals(EXTERNAL_SUBTITLE_ID, model.ui.value.selectedSubtitleId)
        assertTrue(model.ui.value.hasSubtitleFile)
    }

    @Test fun canAddSubtitlesOnlyForLocalVideosWithPicker() = runPlayer { store ->
        LocalSubtitleImport.pick = {}
        assertFalse(model(store, channelId = "c").ui.value.canAddSubtitles)
        store.clear()
        assertTrue(model(store, videoId = "v1").ui.value.canAddSubtitles)
        store.clear()
        LocalSubtitleImport.pick = null
        assertFalse(model(store, videoId = "v1").ui.value.canAddSubtitles)
    }

    @Test fun addSubtitleFileCallsPickerWithVideoId() = runPlayer { store ->
        val picks = mutableListOf<String>()
        LocalSubtitleImport.pick = { picks += it }
        val model = model(store, videoId = "v1")
        model.openSubtitleMenu()
        model.addSubtitleFile()
        assertEquals(listOf("v1"), picks)
        assertFalse(model.ui.value.subtitleMenuVisible)
    }

    @Test fun subtitleImportAddedReloadsAndShowsStatus() = runPlayer { store ->
        val model = model(store, videoId = "v1")
        assertFalse(model.ui.value.hasSubtitleFile)
        files["new.srt"] = srt
        videos.setSubtitleFile("v1", "new.srt")
        LocalSubtitleImport.report(SubtitleImportOutcome("v1", SubtitleImportResult.ADDED))
        runCurrent()
        assertEquals(PlayerStatus.SubtitlesAdded, model.ui.value.status)
        assertEquals(EXTERNAL_SUBTITLE_ID, model.ui.value.selectedSubtitleId)
        assertTrue(model.ui.value.subtitleTracks.single().isExternal)
        assertTrue(model.ui.value.hasSubtitleFile)
    }

    @Test fun subtitleImportFailureShowsStatus() = runPlayer { store ->
        val model = model(store, videoId = "v1")
        LocalSubtitleImport.report(SubtitleImportOutcome("v1", SubtitleImportResult.TOO_LARGE))
        runCurrent()
        assertEquals(PlayerStatus.SubtitlesFailed(SubtitleImportResult.TOO_LARGE), model.ui.value.status)
        assertTrue(model.ui.value.subtitleTracks.isEmpty())
    }

    @Test fun outcomeForOtherVideoIsIgnored() = runPlayer { store ->
        val model = model(store, videoId = "v1")
        LocalSubtitleImport.report(SubtitleImportOutcome("v2", SubtitleImportResult.ADDED))
        runCurrent()
        assertNull(model.ui.value.status)
    }

    @Test fun removeSubtitleFileClearsTrackAndStoredName() = runPlayer { store ->
        val deleted = mutableListOf<String>()
        val model = PlayerViewModel("", channels, settings, session(), initialLocalVideoId = "v2", localVideos = videos,
            deleteSubtitleFile = { deleted += it }, ioDispatcher = UnconfinedTestDispatcher(testScheduler))
        store.put("player", model)
        runCurrent()
        assertTrue(model.ui.value.hasSubtitleFile)
        model.removeSubtitleFile()
        runCurrent()
        assertEquals(listOf("v2.srt"), deleted)
        assertNull(videos.get("v2")!!.subtitleFileName)
        assertFalse(model.ui.value.hasSubtitleFile)
        assertNull(model.ui.value.selectedSubtitleId)
        assertTrue(model.ui.value.subtitleTracks.isEmpty())
    }
}
