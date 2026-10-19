package com.alicious.streambox.presentation.screens.videos

import com.alicious.streambox.domain.model.LocalVideo
import com.alicious.streambox.fakes.FakeLocalVideoRepository
import com.alicious.streambox.fakes.FakePlaylistRepository
import com.alicious.streambox.fakes.FakeSettingsRepository
import com.alicious.streambox.fakes.FakeStreamPlayer
import com.alicious.streambox.fakes.RecordingAnalytics
import com.alicious.streambox.player.PlaybackSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class VideosViewModelTest {
    @Test fun deleteRemovesVideoAndSubtitleFiles() = runTest {
        val videos = FakeLocalVideoRepository(
            listOf(LocalVideo("v1", "Film", "f.mov", 1, 0, 1, 0, subtitleFileName = "s.srt")),
        )
        val session = PlaybackSession(
            createPlayer = { FakeStreamPlayer() },
            repository = FakePlaylistRepository(),
            settingsRepository = FakeSettingsRepository(),
            analytics = RecordingAnalytics(),
            scope = CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler)),
            localVideos = videos,
        )
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        try {
            val deleted = mutableListOf<String>()
            val model = VideosViewModel(videos, session, deleteFile = { deleted += it })
            model.delete(videos.videos.value.single())
            assertEquals(listOf("f.mov", "s.srt"), deleted)
            assertTrue(videos.videos.value.isEmpty())
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test fun deleteRemovesASubtitleAttachedAfterTheListSnapshot() = runTest {
        val videos = FakeLocalVideoRepository(listOf(LocalVideo("v1", "Film", "f.mov", 1, 0, 1, 0)))
        val session = PlaybackSession(
            createPlayer = { FakeStreamPlayer() },
            repository = FakePlaylistRepository(),
            settingsRepository = FakeSettingsRepository(),
            analytics = RecordingAnalytics(),
            scope = CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler)),
            localVideos = videos,
        )
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        try {
            val snapshot = videos.videos.value.single()
            videos.setSubtitleFile("v1", "late.srt")
            val deleted = mutableListOf<String>()
            VideosViewModel(videos, session, deleteFile = { deleted += it }).delete(snapshot)
            assertEquals(listOf("f.mov", "late.srt"), deleted)
            assertTrue(videos.videos.value.isEmpty())
        } finally {
            Dispatchers.resetMain()
        }
    }
}
