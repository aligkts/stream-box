package com.alicious.streambox.domain.playlist

import com.alicious.streambox.data.network.StreamProbe
import com.alicious.streambox.domain.model.Channel
import com.alicious.streambox.domain.model.Playlist
import com.alicious.streambox.domain.model.SourceType
import com.alicious.streambox.fakes.FakeChannelHealthRepository
import com.alicious.streambox.fakes.FakePlaylistRepository
import com.alicious.streambox.fakes.FakeSettingsRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ChannelHealthCheckerTest {

    private fun playlist(id: String, type: SourceType = SourceType.M3U, userAgent: String? = null) =
        Playlist(id = id, name = id, sourceType = type, userAgent = userAgent, createdAt = 0, updatedAt = 0)

    private fun channel(id: String, playlistId: String = "p1") =
        Channel(id = id, playlistId = playlistId, name = id, streamUrl = "https://example.test/$id.m3u8")

    private var clock = 1_000_000L
    private val health = FakeChannelHealthRepository()
    private val settings = FakeSettingsRepository()
    private val probed = mutableListOf<String>()
    private var answers: (String) -> Boolean? = { true }

    private val probe = StreamProbe { url, _ ->
        val id = url.substringAfterLast('/').removeSuffix(".m3u8")
        probed += id
        answers(id)
    }

    private fun checker(repository: FakePlaylistRepository, batchSize: Int = 40) = ChannelHealthChecker(
        playlists = repository,
        health = health,
        settings = settings,
        probe = probe,
        now = { clock },
        maxAgeMillis = 1_000,
        batchSize = batchSize,
    ).also { health.channelsOfPlaylist = { id -> repository.channels.value.filter { it.playlistId == id }.map { it.id }.toSet() } }

    private suspend fun unavailable() = health.observeUnavailableIds().first()

    @Test
    fun recordsWhichChannelsAnswer() = runTest {
        answers = { it != "dead" }
        checker(FakePlaylistRepository(listOf(playlist("p1")), channels = listOf(channel("ok"), channel("dead")))).checkAll()
        assertEquals(setOf("dead"), unavailable())
        assertEquals(setOf("ok", "dead"), health.rows.value.keys)
    }

    @Test
    fun xtreamPlaylistsAreNeverProbed() = runTest {
        checker(
            FakePlaylistRepository(listOf(playlist("x", SourceType.XTREAM)), channels = listOf(channel("a", "x"))),
        ).checkAll()
        assertTrue(probed.isEmpty())
    }

    @Test
    fun nothingIsStoredWhenNoChannelAnswers() = runTest {
        answers = { false } // most likely the phone is offline
        checker(FakePlaylistRepository(listOf(playlist("p1")), channels = listOf(channel("a"), channel("b")))).checkAll()
        assertTrue(health.rows.value.isEmpty())
    }

    @Test
    fun failedBatchAfterGoodOneIsStoredOnlyIfNetworkStillWorks() = runTest {
        val channels = listOf(channel("good"), channel("dead1"), channel("dead2"))
        answers = { it == "good" }
        checker(FakePlaylistRepository(listOf(playlist("p1")), channels = channels), batchSize = 1).checkAll()
        assertEquals(setOf("dead1", "dead2"), unavailable())
    }

    @Test
    fun runStopsWhenNetworkGoesAwayMidway() = runTest {
        val channels = listOf(channel("good"), channel("later"))
        var online = true
        answers = { if (it == "good" && online) true.also { online = false } else false }
        checker(FakePlaylistRepository(listOf(playlist("p1")), channels = channels), batchSize = 1).checkAll()
        assertEquals(emptySet(), unavailable())
        assertEquals(setOf("good"), health.rows.value.keys)
    }

    @Test
    fun recentlyCheckedChannelsAreSkipped() = runTest {
        val repository = FakePlaylistRepository(listOf(playlist("p1")), channels = listOf(channel("a")))
        checker(repository).checkAll()
        probed.clear()
        clock += 500
        checker(repository).checkAll()
        assertTrue(probed.isEmpty())
        clock += 1_000
        checker(repository).checkAll()
        assertEquals(listOf("a"), probed)
    }

    @Test
    fun nothingRunsWhenHidingIsOff() = runTest {
        settings.hideUnavailable.value = false
        checker(FakePlaylistRepository(listOf(playlist("p1")), channels = listOf(channel("a")))).checkAll()
        assertTrue(probed.isEmpty())
    }

    @Test
    fun uncheckableUrlsStayUnknown() = runTest {
        answers = { if (it == "rtmp") null else true }
        checker(FakePlaylistRepository(listOf(playlist("p1")), channels = listOf(channel("rtmp"), channel("a")))).checkAll()
        assertEquals(setOf("a"), health.rows.value.keys)
    }

    @Test
    fun playingMarksAvailable() = runTest {
        health.record(mapOf("a" to false), 0)
        checker(FakePlaylistRepository()).markAvailable("a")
        assertEquals(emptySet(), unavailable())
    }
}
