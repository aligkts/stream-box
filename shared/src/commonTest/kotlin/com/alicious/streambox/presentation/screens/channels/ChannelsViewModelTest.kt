package com.alicious.streambox.presentation.screens.channels

import com.alicious.streambox.domain.model.Playlist
import com.alicious.streambox.domain.model.SourceType
import com.alicious.streambox.domain.playlist.XtreamHealthOptIn
import com.alicious.streambox.fakes.FakeChannelHealthRepository
import com.alicious.streambox.fakes.FakePlaylistRepository
import com.alicious.streambox.fakes.FakeSettingsRepository
import com.alicious.streambox.fakes.RecordingAnalytics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ChannelsViewModelTest {
    @AfterTest fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.state(type: SourceType): ChannelsUiState {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val repository = FakePlaylistRepository(
            playlists = listOf(Playlist(id = "p", name = "P", sourceType = type, createdAt = 0, updatedAt = 0)),
        )
        val vm = ChannelsViewModel(
            "p", repository, RecordingAnalytics(),
            health = FakeChannelHealthRepository(), settings = FakeSettingsRepository(),
            xtreamHealth = XtreamHealthOptIn(FakeSettingsRepository()), requestHealthCheck = {},
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
        return vm.state.value
    }

    @Test fun xtreamShowsMoviesAndSeriesAction() = runTest {
        assertTrue(state(SourceType.XTREAM).showsMoviesAndSeries)
    }

    @Test fun m3uDoesNot() = runTest {
        assertFalse(state(SourceType.M3U).showsMoviesAndSeries)
    }
}
