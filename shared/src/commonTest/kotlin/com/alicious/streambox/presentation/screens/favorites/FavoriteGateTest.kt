package com.alicious.streambox.presentation.screens.favorites

import com.alicious.streambox.domain.model.Channel
import com.alicious.streambox.domain.playlist.XtreamHealthOptIn
import com.alicious.streambox.fakes.FakePlaylistRepository
import com.alicious.streambox.fakes.FakeChannelHealthRepository
import com.alicious.streambox.fakes.FakeSettingsRepository
import com.alicious.streambox.fakes.RecordingAnalytics
import com.alicious.streambox.presentation.screens.channels.ChannelsViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Favorites are free: nothing about billing may stand between a tap and the saved favorite. */
@OptIn(ExperimentalCoroutinesApi::class)
class FavoriteGateTest {

    private val channel = Channel(id = "a", playlistId = "p1", name = "A", streamUrl = "https://example.test/a.m3u8")
    private val repository = FakePlaylistRepository(channels = listOf(channel))

    @BeforeTest
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun channels_toggleFavorite_savesWithoutAnyBillingDependency() = runTest {
        val viewModel = ChannelsViewModel(
            "p1", repository, RecordingAnalytics(),
            health = FakeChannelHealthRepository(), settings = FakeSettingsRepository(),
            xtreamHealth = XtreamHealthOptIn(FakeSettingsRepository()), requestHealthCheck = {},
        )
        viewModel.toggleFavorite(channel)
        assertTrue(repository.channels.value.single().isFavorite)
    }

    @Test
    fun favorites_toggleFavorite_savesAndRemoves() = runTest {
        val viewModel = FavoritesViewModel(repository, RecordingAnalytics())
        viewModel.toggleFavorite(channel)
        assertTrue(repository.channels.value.single().isFavorite)
        viewModel.toggleFavorite(repository.channels.value.single())
        assertFalse(repository.channels.value.single().isFavorite)
    }
}
