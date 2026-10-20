package com.alicious.streambox.presentation.screens.search

import com.alicious.streambox.analytics.AnalyticsEvents
import com.alicious.streambox.domain.model.Channel
import com.alicious.streambox.domain.model.LocalVideo
import com.alicious.streambox.domain.model.Playlist
import com.alicious.streambox.domain.model.SourceType
import com.alicious.streambox.domain.repository.PlaylistRepository
import com.alicious.streambox.domain.search.SearchCatalog
import com.alicious.streambox.fakes.FakeLocalVideoRepository
import com.alicious.streambox.fakes.FakePlaylistRepository
import com.alicious.streambox.fakes.FakeSettingsRepository
import com.alicious.streambox.fakes.FakeStreamPlayer
import com.alicious.streambox.fakes.RecordingAnalytics
import com.alicious.streambox.player.PlaybackSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class SearchViewModelTest {
    private fun channel(id: String, name: String, playlistId: String) =
        Channel(id = id, playlistId = playlistId, name = name, streamUrl = "https://example.test/$id.m3u8")

    private fun playlist(id: String, name: String) =
        Playlist(id = id, name = name, sourceType = SourceType.M3U, createdAt = 0, updatedAt = 0)

    private val fake = FakePlaylistRepository(
        playlists = listOf(playlist("p1", "Home list"), playlist("p2", "Travel list")),
        channels = listOf(
            channel("a", "Sky Sports 1", "p1"),
            channel("c", "BeIN Sports", "p2"),
            channel("b", "Sky Sports 2", "p1"),
            channel("n", "News 24", "p1"),
        ),
    )

    /** Every token list the catalog asked the repository for, in order. */
    private var failSearch = false
    private val searches = mutableListOf<List<String>>()
    private val repository: PlaylistRepository = object : PlaylistRepository by fake {
        override suspend fun searchChannels(tokens: List<String>, limit: Int, hideUnavailable: Boolean): List<Channel> {
            if (failSearch) error("private provider detail")
            searches += tokens
            return fake.searchChannels(tokens, limit, hideUnavailable)
        }
    }
    private val videos = FakeLocalVideoRepository(
        listOf(LocalVideo("v1", "Sports day", "v1.mov", 1, 0, 1, 0)),
    )
    private val analytics = RecordingAnalytics()

    private fun TestScope.session() = PlaybackSession(
            createPlayer = { FakeStreamPlayer() },
            repository = repository,
            settingsRepository = FakeSettingsRepository(),
            analytics = RecordingAnalytics(),
            scope = CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler)),
            localVideos = videos,
        )

    private fun TestScope.model(session: PlaybackSession = session()) =
        SearchViewModel(SearchCatalog(repository, videos, FakeSettingsRepository()), session, analytics)

    @Test fun debounceAndCancel() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val model = model()
            model.onQuery("sp")
            advanceTimeBy(100)
            model.onQuery("spo")
            advanceTimeBy(100)
            model.onQuery("sport")
            advanceUntilIdle()

            assertEquals(listOf(listOf("sport")), searches)
            assertEquals("sport", model.ui.value.query)
            assertEquals(listOf("a", "c", "b"), model.ui.value.channels.map { it.channel.id })
            assertEquals(listOf("v1"), model.ui.value.videos.map { it.id })
            assertFalse(model.ui.value.searching)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test fun queueIsSamePlaylistHits() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val session = session()
            val model = model(session)
            model.onQuery("sports")
            advanceUntilIdle()

            model.playChannel(model.ui.value.channels.first { it.channel.id == "a" })
            advanceUntilIdle()
            assertEquals("a", session.current.value?.id)
            assertTrue(session.hasNext.value)

            session.next()
            advanceUntilIdle()
            // The p2 hit between them is skipped and the non-matching p1 channel is not queued.
            assertEquals("b", session.current.value?.id)
            assertFalse(session.hasNext.value)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test fun analyticsCarryNoQuery() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val model = model()
            model.onQuery("sports")
            advanceUntilIdle()
            model.onQuery("zzzz")
            advanceUntilIdle()

            val tracked = analytics.events.filter { it.first == AnalyticsEvents.SEARCH_PERFORMED }
            assertEquals(
                listOf(
                    mapOf(AnalyticsEvents.PARAM_SURFACE to "phone", AnalyticsEvents.PARAM_RESULT_COUNT to "1-10"),
                    mapOf(AnalyticsEvents.PARAM_SURFACE to "phone", AnalyticsEvents.PARAM_RESULT_COUNT to "0"),
                ),
                tracked.map { it.second },
            )
            analytics.events.forEach { (event, params) ->
                assertFalse("sports" in event || "zzzz" in event)
                params.values.forEach { assertFalse("sports" in it || "zzzz" in it) }
            }
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test fun tooShortShowsHint() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val model = model()
            model.onQuery("sports")
            advanceUntilIdle()
            model.onQuery("s")
            advanceUntilIdle()

            assertTrue(model.ui.value.tooShort)
            assertTrue(model.ui.value.channels.isEmpty())
            assertTrue(model.ui.value.videos.isEmpty())
            assertFalse(model.ui.value.searching)
            assertEquals(listOf(listOf("sports")), searches)

            model.onQuery("")
            assertFalse(model.ui.value.tooShort)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test fun failedSearchClearsLoadingAndCanRetry() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val model = model()
            model.onQuery("sports")
            advanceUntilIdle()
            failSearch = true
            model.onQuery("news")
            advanceUntilIdle()
            assertFalse(model.ui.value.searching)
            assertTrue(model.ui.value.channels.isEmpty())
            assertTrue(model.ui.value.videos.isEmpty())
            failSearch = false
            model.onQuery("sports")
            advanceUntilIdle()
            assertEquals(3, model.ui.value.channels.size)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test fun stateDescriptionRedactsTypedText() {
        assertFalse(SearchUi(query = "private-search-text").toString().contains("private-search-text"))
    }

    @Test fun countBuckets() {
        assertEquals("0", AnalyticsEvents.countBucket(0))
        assertEquals("1-10", AnalyticsEvents.countBucket(1))
        assertEquals("1-10", AnalyticsEvents.countBucket(10))
        assertEquals(">10", AnalyticsEvents.countBucket(11))
    }
}
