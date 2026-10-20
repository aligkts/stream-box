package com.alicious.streambox.carplay

import com.alicious.streambox.analytics.AnalyticsEvents
import com.alicious.streambox.domain.model.Channel
import com.alicious.streambox.domain.model.LocalVideo
import com.alicious.streambox.domain.search.SearchCatalog
import com.alicious.streambox.fakes.FakeLocalVideoRepository
import com.alicious.streambox.fakes.FakePlaylistRepository
import com.alicious.streambox.fakes.FakeSettingsRepository
import com.alicious.streambox.fakes.RecordingAnalytics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class CarSearchTest {

    private fun channel(id: String, name: String) = Channel(
        id = id, playlistId = "p1", name = name, streamUrl = "https://example.test/$id.m3u8",
    )

    private val repository = FakePlaylistRepository(
        channels = (1..60).map { channel("s$it", "Sport $it") } + channel("n1", "News 24"),
    )
    private val videos = FakeLocalVideoRepository(
        listOf(
            LocalVideo(
                id = "v1", title = "Sport highlights", fileName = "v1.mov",
                durationMillis = 0, positionMillis = 0, sizeBytes = 0, addedAt = 0,
            ),
        ),
    )
    private val analytics = RecordingAnalytics()

    private fun TestScope.carSearch() = CarSearch(
        catalog = SearchCatalog(repository, videos, FakeSettingsRepository()),
        scope = CoroutineScope(backgroundScope.coroutineContext + StandardTestDispatcher(testScheduler)),
        analytics = analytics,
    )

    @Test
    fun applyKeyAppendsDeletesClears() {
        assertEquals("S", applyKey("", "S"))
        assertEquals("SK", applyKey("S", "K"))
        assertEquals("SK7", applyKey("SK", "7"))
        assertEquals("SK ", applyKey("SK", "␣"))
        // No leading or doubled spaces.
        assertEquals("", applyKey("", "␣"))
        assertEquals("SK ", applyKey("SK ", "␣"))
        assertEquals("S", applyKey("SK", "⌫"))
        assertEquals("", applyKey("", "⌫"))
        assertEquals("", applyKey("SKY NEWS", "Clear"))
        // A key that is not on the grid changes nothing.
        assertEquals("SK", applyKey("SK", "?"))
    }

    @Test
    fun blockedKeyPreservesQuery() {
        for (key in CarSearchKeys.rows.flatten()) {
            assertEquals("SKY", applyParkedKey("SKY", key, false))
        }
        assertEquals("SKYA", applyParkedKey("SKY", "A", true))
    }

    @Test
    fun capsAt40() {
        val full = "A".repeat(40)
        assertEquals(full, applyKey(full, "B"))
        assertEquals(full, applyKey(full, "␣"))
        assertEquals("A".repeat(39), applyKey(full, "⌫"))
        assertEquals("A".repeat(40), applyKey("A".repeat(39), "A"))
    }

    @Test
    fun gridHasLettersAndDigits() {
        val keys = CarSearchKeys.rows.flatten()
        val expected = ('A'..'Z').map { it.toString() } + ('0'..'9').map { it.toString() } + listOf("␣", "⌫", "Clear")
        assertEquals(expected.toSet(), keys.toSet())
        assertEquals(keys.size, keys.toSet().size, "each key appears once")
        // Every key is a key applyKey understands.
        keys.forEach { key -> assertTrue(key == "⌫" || key == "Clear" || key == "␣" || applyKey("", key) == key) }
    }

    @Test
    fun searchUsesLimit50AndDebounces() = runTest {
        var channels: List<Channel>? = null
        var found: List<LocalVideo>? = null
        carSearch().search("sport") { c, v -> channels = c; found = v }

        advanceTimeBy(249)
        runCurrent()
        assertNull(channels, "no search before the 250 ms debounce")

        advanceTimeBy(2)
        runCurrent()
        assertEquals(50, assertNotNull(channels).size)
        assertEquals(listOf("v1"), found?.map { it.id })
        // Analytics carries only the surface and a count bucket, never the query.
        assertEquals(
            listOf(
                AnalyticsEvents.SEARCH_PERFORMED to mapOf(
                    AnalyticsEvents.PARAM_SURFACE to "car",
                    AnalyticsEvents.PARAM_RESULT_COUNT to ">10",
                ),
            ),
            analytics.events,
        )
    }

    @Test
    fun cancelStopsCallback() = runTest {
        var called = false
        val search = carSearch()
        search.search("sport") { _, _ -> called = true }.cancel()
        advanceTimeBy(1_000)
        runCurrent()
        assertFalse(called)

        // A newer query replaces an older one that is still waiting: only the last one answers.
        val answers = mutableListOf<Int>()
        search.search("sport") { c, _ -> answers += c.size }
        search.search("news") { c, _ -> answers += c.size }
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(listOf(1), answers)
        assertTrue(analytics.events.size == 1)
    }

    @Test
    fun tooShortQueryAnswersEmptyAtOnce() = runTest {
        var channels: List<Channel>? = null
        carSearch().search("S") { c, _ -> channels = c }
        runCurrent()
        assertEquals(emptyList(), channels)
        assertTrue(analytics.events.isEmpty())
    }
}
