package com.alicious.streambox.domain.playlist

import com.alicious.streambox.data.network.ProbeOutcome
import com.alicious.streambox.data.network.StreamProbe
import com.alicious.streambox.domain.model.Channel
import com.alicious.streambox.domain.model.Playlist
import com.alicious.streambox.domain.model.SourceType
import com.alicious.streambox.fakes.FakeChannelHealthRepository
import com.alicious.streambox.fakes.FakePlaylistRepository
import com.alicious.streambox.fakes.FakeSettingsRepository
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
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
    private var outcomes: (String) -> ProbeOutcome = { ProbeOutcome.Available }
    private var onProbe: suspend (String) -> Unit = {}
    private val probeCalls = mutableListOf<String>()
    private var inFlight = 0
    private var maxInFlight = 0
    private var checksInFlight = 0
    private var maxChecksInFlight = 0
    private val idle = MutableStateFlow(true)
    private val optIn = XtreamHealthOptIn(settings)

    private fun idOf(url: String) = url.substringAfterLast('/').removeSuffix(".m3u8")

    private val probe = object : StreamProbe {
        override suspend fun check(url: String, userAgent: String?): Boolean? {
            val id = idOf(url)
            probed += id
            checksInFlight++
            maxChecksInFlight = maxOf(maxChecksInFlight, checksInFlight)
            try {
                delay(10)
            } finally {
                checksInFlight--
            }
            return answers(id)
        }

        override suspend fun probe(url: String, userAgent: String?): ProbeOutcome {
            val id = idOf(url)
            probed += id
            probeCalls += id
            inFlight++
            maxInFlight = maxOf(maxInFlight, inFlight)
            try {
                delay(10)
                onProbe(id)
            } finally {
                inFlight--
            }
            return outcomes(id)
        }
    }

    private fun xtream(vararg ids: String) = FakePlaylistRepository(
        listOf(playlist("x", SourceType.XTREAM)),
        channels = ids.map { channel(it, "x") },
    )

    private fun checker(repository: FakePlaylistRepository, batchSize: Int = 40, xtreamBatchSize: Int = 10) = ChannelHealthChecker(
        playlists = repository,
        health = health,
        settings = settings,
        probe = probe,
        optIn = optIn,
        playbackIdle = idle,
        now = { clock },
        maxAgeMillis = 1_000,
        batchSize = batchSize,
        xtreamBatchSize = xtreamBatchSize,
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
    fun xtreamPlaylistNotOptedIn_isNeverProbed() = runTest {
        checker(
            FakePlaylistRepository(listOf(playlist("x", SourceType.XTREAM)), channels = listOf(channel("a", "x"))),
        ).checkAll()
        assertTrue(probed.isEmpty())
    }

    @Test
    fun healthCheckSkipsMediaServers() = runTest {
        checker(
            FakePlaylistRepository(
                listOf(playlist("s", SourceType.MEDIA_SERVER)),
                channels = listOf(channel("a", "s")),
            ),
        ).checkAll()
        assertTrue(probed.isEmpty())
        assertTrue(health.rows.value.isEmpty())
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

    @Test
    fun optedInXtream_probesOneAtATime() = runTest {
        optIn.setEnabled("x", true)
        checker(xtream("a", "b", "c")).checkAll()
        assertEquals(listOf("a", "b", "c"), probed)
        assertEquals(1, maxInFlight)
        assertEquals(setOf("a", "b", "c"), health.rows.value.keys)
    }

    @Test
    fun optedInXtream_skippedWhilePlaying() = runTest {
        optIn.setEnabled("x", true)
        idle.value = false
        checker(xtream("a")).checkAll()
        assertTrue(probed.isEmpty())
    }

    @Test
    fun connectionLimit_stopsRunWithoutMarkingChannel() = runTest {
        optIn.setEnabled("x", true)
        outcomes = { if (it == "b") ProbeOutcome.ConnectionLimit else ProbeOutcome.Available }
        checker(xtream("a", "b", "c"), xtreamBatchSize = 1).checkAll()
        assertEquals(listOf("a", "b"), probed)
        assertEquals(setOf("a"), health.rows.value.keys)
        assertTrue(unavailable().isEmpty())
    }

    @Test
    fun limitOnFirstChannel_storesNothing() = runTest {
        optIn.setEnabled("x", true)
        outcomes = { ProbeOutcome.ConnectionLimit }
        checker(xtream("a", "b")).checkAll()
        assertEquals(listOf("a"), probed)
        assertTrue(health.rows.value.isEmpty())
    }

    @Test
    fun playbackStart_cancelsXtreamRunAndRecordsNothingFromCutProbe() = runTest {
        optIn.setEnabled("x", true)
        onProbe = { if (it == "b") { idle.value = false; awaitCancellation() } }
        checker(xtream("a", "b", "c"), xtreamBatchSize = 1).checkAll()
        assertEquals(listOf("a", "b"), probed)
        assertEquals(setOf("a"), health.rows.value.keys)
        assertEquals(0, inFlight)
    }

    @Test
    fun xtreamNotCheckable_isNotRecorded() = runTest {
        optIn.setEnabled("x", true)
        outcomes = { if (it == "rtmp") ProbeOutcome.NotCheckable else ProbeOutcome.Available }
        checker(xtream("rtmp", "a")).checkAll()
        assertEquals(setOf("a"), health.rows.value.keys)
    }

    @Test
    fun xtreamNothingStoredWhenNoChannelAnswers() = runTest {
        optIn.setEnabled("x", true)
        outcomes = { ProbeOutcome.Unavailable }
        checker(xtream("a", "b")).checkAll()
        assertTrue(health.rows.value.isEmpty())
    }

    @Test
    fun xtreamSkippedWhenHidingIsOff() = runTest {
        optIn.setEnabled("x", true)
        settings.hideUnavailable.value = false
        checker(xtream("a")).checkAll()
        assertTrue(probed.isEmpty())
    }

    @Test
    fun m3uStillUsesCheckAndConcurrencyFour() = runTest {
        answers = { it != "dead" }
        val ids = listOf("dead", "b", "c", "d", "e", "f", "g", "h")
        checker(FakePlaylistRepository(listOf(playlist("p1")), channels = ids.map { channel(it) })).checkAll()
        assertEquals(setOf("dead"), unavailable())
        assertTrue(probeCalls.isEmpty())
        assertEquals(4, maxChecksInFlight)
    }

    @Test
    fun optInDefaultsOffAndPersists() = runTest {
        assertFalse(optIn.isEnabled("x"))
        optIn.setEnabled("x", true)
        assertTrue(XtreamHealthOptIn(settings).isEnabled("x"))
        assertEquals("true", settings.values["xtream_health_opt_in:x"])
        optIn.setEnabled("x", false)
        assertFalse(optIn.isEnabled("x"))
    }
}
