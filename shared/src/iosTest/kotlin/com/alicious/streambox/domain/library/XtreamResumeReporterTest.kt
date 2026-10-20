package com.alicious.streambox.domain.library

import app.cash.sqldelight.driver.native.inMemoryDriver
import com.alicious.streambox.data.repository.SqlDelightPlaylistRepository
import com.alicious.streambox.data.repository.SqlDelightXtreamResumeRepository
import com.alicious.streambox.db.StreamBoxDatabase
import com.alicious.streambox.domain.model.Playlist
import com.alicious.streambox.domain.model.SourceType
import com.alicious.streambox.domain.repository.XtreamResumeRow
import com.alicious.streambox.player.ServerEntry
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
class XtreamResumeReporterTest {
    private val testDispatcher = StandardTestDispatcher()
    private val database = StreamBoxDatabase(inMemoryDriver(StreamBoxDatabase.Schema))
    private var clock = 1_000L
    private val repo = SqlDelightXtreamResumeRepository(database, now = { clock }, io = testDispatcher)

    init {
        // Saves only land for a playlist that exists.
        listOf("x1", "p1", "p2").forEach { id ->
            database.playlistQueries.insert(
                id = id, name = id, source_type = SourceType.XTREAM.name, m3u_url = null, user_agent = null,
                xtream_server_url = null, xtream_username = null, xtream_password = null, media_server_kind = null,
                media_server_url = null, media_server_user_id = null, media_server_user_name = null,
                created_at = 0, updated_at = 0,
            )
        }
    }

    /** Not backgroundScope: advanceUntilIdle skips background work. Cancelled after each test. */
    private val reporterJob = Job()

    @AfterTest fun tearDown() = reporterJob.cancel()

    private fun reporter() = XtreamResumeReporter(repo, CoroutineScope(testDispatcher + reporterJob))

    private fun entry(playlistId: String = "x1", itemId: String = "vod:1", title: String = "Movie One") = ServerEntry(
        playlistId = playlistId, itemId = itemId, title = title, startMillis = 0, durationMillis = 7_200_000,
        playSessionId = "", candidates = listOf("http://h/movie/u/p/1.mp4"),
    )

    @Test fun persistsAndListsContinueWatching() = runTest(testDispatcher) {
        val reporter = reporter()

        reporter.started(entry(), 0)
        reporter.progress(entry(), 600_000, paused = false)
        // Near the end: beyond the resume threshold, so it is not offered again.
        reporter.started(entry(itemId = "vod:2", title = "Movie Two"), 0)
        reporter.stopped(entry(itemId = "vod:2", title = "Movie Two"), 7_195_000)
        reporter.progress(entry(itemId = "ep:3", title = "Episode Three"), 120_000, paused = true)
        advanceUntilIdle()

        val positions = repo.positions("x1")
        assertEquals(600_000L to 7_200_000L, positions["vod:1"])
        assertEquals(7_195_000L to 7_200_000L, positions["vod:2"])
        assertEquals(120_000L to 7_200_000L, positions["ep:3"])
        assertEquals(
            listOf(
                XtreamResumeRow("ep:3", "Episode Three", 120_000, 7_200_000),
                XtreamResumeRow("vod:1", "Movie One", 600_000, 7_200_000),
            ),
            repo.continueWatching("x1"),
        )
    }

    @Test fun durationKeepsTheLargerValue() = runTest(testDispatcher) {
        repo.save("x1", "vod:1", "Movie One", 600_000, 7_200_000)
        repo.save("x1", "vod:1", "Movie One", 700_000, 0)

        assertEquals(700_000L to 7_200_000L, repo.positions("x1")["vod:1"])
    }

    @Test fun continueWatchingHonoursLimit() = runTest(testDispatcher) {
        repeat(5) { repo.save("x1", "vod:$it", "M$it", 60_000, 7_200_000) }

        assertEquals(listOf("vod:4", "vod:3"), repo.continueWatching("x1", limit = 2).map { it.itemId })
    }

    @Test fun rowsArePerPlaylist() = runTest(testDispatcher) {
        val reporter = reporter()

        reporter.progress(entry(playlistId = "p1"), 600_000, paused = false)
        reporter.progress(entry(playlistId = "p2"), 900_000, paused = false)
        advanceUntilIdle()

        assertEquals(600_000L, repo.positions("p1")["vod:1"]?.first)
        assertEquals(900_000L, repo.positions("p2")["vod:1"]?.first)
        assertEquals(listOf(600_000L), repo.continueWatching("p1").map { it.positionMillis })
        assertEquals(listOf(900_000L), repo.continueWatching("p2").map { it.positionMillis })
    }

    @Test fun deletePlaylistRemovesResumeRows() = runTest(testDispatcher) {
        val playlists = SqlDelightPlaylistRepository(database)
        listOf("p1", "p2").forEach {
            playlists.upsertPlaylist(
                Playlist(id = it, name = it, sourceType = SourceType.XTREAM, createdAt = 0, updatedAt = 0),
            )
        }
        repo.save("p1", "vod:1", "Movie One", 600_000, 7_200_000)
        repo.save("p2", "vod:1", "Movie One", 600_000, 7_200_000)

        playlists.deletePlaylist("p1")

        assertTrue(repo.positions("p1").isEmpty())
        assertTrue(repo.continueWatching("p1").isEmpty())
        assertEquals(setOf("vod:1"), repo.positions("p2").keys)
    }

    @Test fun failingRepositoryIsSwallowedAndLaterReportsStillSave() = runTest(testDispatcher) {
        var fail = true
        val flaky = object : com.alicious.streambox.domain.repository.XtreamResumeRepository by repo {
            override suspend fun save(
                playlistId: String, itemId: String, title: String, positionMillis: Long, durationMillis: Long,
            ) {
                if (fail) { fail = false; error("disk full") }
                repo.save(playlistId, itemId, title, positionMillis, durationMillis)
            }
        }
        val reporter = XtreamResumeReporter(flaky, CoroutineScope(testDispatcher + reporterJob))

        reporter.started(entry(), 0)
        reporter.progress(entry(), 600_000, paused = false)
        advanceUntilIdle()

        assertEquals(600_000L, repo.positions("x1")["vod:1"]?.first)
    }

    @Test fun stoppingNearTheLearnedEndDropsFromContinueWatching() = runTest(testDispatcher) {
        val reporter = reporter()
        // The panel gave no duration; the session reports the player's once it is known.
        val unknown = entry().copy(durationMillis = 0)
        reporter.started(unknown, 0)
        reporter.progress(unknown.copy(durationMillis = 7_200_000), 600_000, paused = false)
        reporter.stopped(unknown.copy(durationMillis = 7_200_000), 7_195_000)
        advanceUntilIdle()

        assertEquals(7_195_000L to 7_200_000L, repo.positions("x1")["vod:1"])
        assertTrue(repo.continueWatching("x1").isEmpty())
    }

    @Test fun saveAfterPlaylistDeletedWritesNothing() = runTest(testDispatcher) {
        val playlists = SqlDelightPlaylistRepository(database)
        playlists.upsertPlaylist(Playlist(id = "p1", name = "p1", sourceType = SourceType.XTREAM, createdAt = 0, updatedAt = 0))
        repo.save("p1", "vod:1", "Movie One", 600_000, 7_200_000)

        playlists.deletePlaylist("p1")
        repo.save("p1", "vod:1", "Movie One", 650_000, 7_200_000)

        assertTrue(repo.positions("p1").isEmpty())
    }
}
