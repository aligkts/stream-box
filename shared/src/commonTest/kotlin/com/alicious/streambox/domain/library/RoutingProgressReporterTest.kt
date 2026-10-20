package com.alicious.streambox.domain.library

import com.alicious.streambox.domain.model.MediaServerKind
import com.alicious.streambox.domain.model.Playlist
import com.alicious.streambox.domain.model.SourceType
import com.alicious.streambox.fakes.FakePlaylistRepository
import com.alicious.streambox.player.ServerEntry
import com.alicious.streambox.player.ServerProgressReporter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class RoutingProgressReporterTest {
    private val testDispatcher = StandardTestDispatcher()
    private val reporterJob = Job()

    @AfterTest fun tearDown() = reporterJob.cancel()

    private class Recording : ServerProgressReporter {
        val calls = mutableListOf<String>()
        override fun started(entry: ServerEntry, positionMillis: Long) { calls += "started:${entry.itemId}:$positionMillis" }
        override fun progress(entry: ServerEntry, positionMillis: Long, paused: Boolean) {
            calls += "progress:${entry.itemId}:$positionMillis:$paused"
        }
        override fun stopped(entry: ServerEntry, positionMillis: Long) { calls += "stopped:${entry.itemId}:$positionMillis" }
    }

    private val playlists = FakePlaylistRepository(
        listOf(
            Playlist(
                id = "s1", name = "Den", sourceType = SourceType.MEDIA_SERVER,
                mediaServerKind = MediaServerKind.JELLYFIN, mediaServerUrl = "http://h:8096", createdAt = 0, updatedAt = 0,
            ),
            Playlist(id = "x1", name = "Panel", sourceType = SourceType.XTREAM, createdAt = 0, updatedAt = 0),
            Playlist(id = "m1", name = "List", sourceType = SourceType.M3U, createdAt = 0, updatedAt = 0),
        ),
    )
    private val mediaServer = Recording()
    private val xtream = Recording()

    private fun reporter() =
        RoutingProgressReporter(playlists, mediaServer, xtream, CoroutineScope(testDispatcher + reporterJob))

    private fun entry(playlistId: String, itemId: String) = ServerEntry(
        playlistId = playlistId, itemId = itemId, title = "T", startMillis = 0, durationMillis = 0,
        playSessionId = "", candidates = emptyList(),
    )

    @Test fun routesBySourceType() = runTest(testDispatcher) {
        val reporter = reporter()

        reporter.started(entry("s1", "jf"), 1)
        reporter.started(entry("x1", "vod:1"), 2)
        advanceUntilIdle()

        assertEquals(listOf("started:jf:1"), mediaServer.calls)
        assertEquals(listOf("started:vod:1:2"), xtream.calls)
    }

    @Test fun unknownOrOtherPlaylistGoesNowhere() = runTest(testDispatcher) {
        val reporter = reporter()

        reporter.started(entry("gone", "a"), 0)
        reporter.progress(entry("m1", "b"), 0, paused = false)
        advanceUntilIdle()

        assertTrue(mediaServer.calls.isEmpty())
        assertTrue(xtream.calls.isEmpty())
    }

    @Test fun keepsOrder() = runTest(testDispatcher) {
        val reporter = reporter()

        reporter.started(entry("x1", "vod:1"), 0)
        reporter.progress(entry("x1", "vod:1"), 10_000, paused = true)
        reporter.stopped(entry("x1", "vod:1"), 20_000)
        reporter.started(entry("s1", "jf"), 0)
        reporter.stopped(entry("s1", "jf"), 5_000)
        advanceUntilIdle()

        assertEquals(listOf("started:vod:1:0", "progress:vod:1:10000:true", "stopped:vod:1:20000"), xtream.calls)
        assertEquals(listOf("started:jf:0", "stopped:jf:5000"), mediaServer.calls)
    }

    @Test fun cachesSourceTypePerPlaylist() = runTest(testDispatcher) {
        val reporter = reporter()
        reporter.started(entry("x1", "vod:1"), 0)
        advanceUntilIdle()

        // Even if the stored playlist changes, the cached source type keeps routing the same way.
        playlists.playlists.value = playlists.playlists.value.map {
            if (it.id == "x1") it.copy(sourceType = SourceType.MEDIA_SERVER) else it
        }
        reporter.stopped(entry("x1", "vod:1"), 1_000)
        advanceUntilIdle()

        assertEquals(listOf("started:vod:1:0", "stopped:vod:1:1000"), xtream.calls)
        assertTrue(mediaServer.calls.isEmpty())
    }
}
