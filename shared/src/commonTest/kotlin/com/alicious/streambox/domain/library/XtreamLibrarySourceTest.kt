package com.alicious.streambox.domain.library

import com.alicious.streambox.data.mediaserver.MediaServerError
import com.alicious.streambox.data.xtream.XtreamAccount
import com.alicious.streambox.data.xtream.XtreamVodApi
import com.alicious.streambox.domain.mediaserver.MediaNode
import com.alicious.streambox.domain.mediaserver.MediaNodeKind
import com.alicious.streambox.domain.model.Playlist
import com.alicious.streambox.domain.model.SourceType
import com.alicious.streambox.domain.repository.XtreamResumeRepository
import com.alicious.streambox.domain.repository.XtreamResumeRow
import com.alicious.streambox.fakes.FakePlaylistRepository
import com.alicious.streambox.player.resumeFrom
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.test.fail

class XtreamLibrarySourceTest {
    private val requests = mutableListOf<String>()
    private var status = HttpStatusCode.OK
    private var bodyOverride: String? = null
    private var unreachable = false
    private var account: XtreamAccount? = XtreamAccount("http://127.0.0.1:9", "u", "p")
    private val resume = FakeResume()

    private fun movies(n: Int) = (1..n).joinToString(",", "[", "]") {
        """{"stream_id":$it,"name":"Movie ${it.toString().padStart(3, '0')}","container_extension":"mp4"}"""
    }

    private val seriesInfo = """
        {"seasons":[],"info":{"name":"Show"},"episodes":{
          "2":[{"id":"601","episode_num":1,"title":"Two One","container_extension":"mkv"}],
          "1":[{"id":"502","episode_num":"2","title":"One Two","container_extension":"mp4","info":{"duration_secs":1300}},
               {"id":"501","episode_num":1,"title":"One One","container_extension":"mp4","info":{"duration_secs":"1200"}}]
        }}
    """.trimIndent()

    private val client = HttpClient(
        MockEngine { request ->
            val p = request.url.parameters
            val action = p["action"].orEmpty()
            requests += action
            if (unreachable) throw IOException("connect failed secret-host alice-user hunter2-pass")
            val body = bodyOverride ?: when (action) {
                "get_vod_categories" -> """[{"category_id":"3","category_name":"Action"},{"category_id":"big","category_name":"Big"}]"""
                "get_vod_streams" -> when (p["category_id"]) {
                    "3" -> """[{"stream_id":11,"name":"Film","container_extension":"mkv"},{"stream_id":"12","name":"No Ext"},{"stream_id":"","name":"Blank"}]"""
                    "big" -> movies(250)
                    else -> "[]"
                }
                "get_series_categories" -> """[{"category_id":9,"category_name":"Drama"}]"""
                "get_series" -> if (p["category_id"] == "9") """[{"series_id":42,"name":"Show"}]""" else "[]"
                "get_series_info" -> if (p["series_id"] == "42") seriesInfo else "{}"
                else -> "[]"
            }
            respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))
        },
    ) { expectSuccess = false }

    private val api = XtreamVodApi(client)

    private fun source(): XtreamLibrarySource {
        var n = 0
        return XtreamLibrarySource("pl", { account }, api, resume, newPlaySessionId = { "psid${++n}" })
    }

    private fun node(id: String, kind: MediaNodeKind, name: String = id) = MediaNode(
        id = id, name = name, kind = kind, playable = false, positionMillis = 0, durationMillis = 0,
        seasonNumber = null, episodeNumber = null, seriesName = null,
    )

    private suspend fun XtreamLibrarySource.path(vararg ids: String): List<MediaNode> {
        var items = root().items
        for (id in ids) {
            val parent = items.first { it.id == id }
            items = children(parent, 0).items
        }
        return items
    }

    @Test fun rootHasContinueWatchingMoviesSeries() = runTest {
        resume.rows["vod:11.mkv"] = Triple("Film", 60_000L, 0L)
        resume.rows["ep:501.mp4"] = Triple("One One", 90_000L, 1_200_000L)
        resume.rows["bogus"] = Triple("Old", 90_000L, 0L)
        val root = source().root()
        assertEquals(listOf("vod", "series"), root.items.map { it.id })
        assertEquals(listOf("Movies", "Series"), root.items.map { it.name })
        assertTrue(root.items.all { it.kind == MediaNodeKind.LIBRARY && !it.playable })
        // Rows the id scheme cannot play are left out.
        assertEquals(listOf("vod:11.mkv", "ep:501.mp4"), root.continueWatching.map { it.id })
        val (movie, episode) = root.continueWatching
        assertEquals(MediaNodeKind.MOVIE, movie.kind)
        assertEquals("mkv", movie.containerExtension)
        assertEquals(60_000L, movie.positionMillis)
        assertEquals(MediaNodeKind.EPISODE, episode.kind)
        assertEquals(1_200_000L, episode.durationMillis)
        assertTrue(movie.playable && episode.playable)
        assertEquals("Film", movie.name)
        // The root is local: no panel call.
        assertEquals(emptyList(), requests)
    }

    @Test fun moviesCategoryListsMovies() = runTest {
        val s = source()
        val cats = s.path("vod")
        assertEquals(listOf("vodcat:3", "vodcat:big"), cats.map { it.id })
        assertEquals(MediaNodeKind.FOLDER, cats[0].kind)
        assertEquals("Action", cats[0].name)
        val movies = s.path("vod", "vodcat:3")
        assertEquals(listOf("vod:11.mkv", "vod:12.mp4"), movies.map { it.id })
        assertTrue(movies.all { it.kind == MediaNodeKind.MOVIE && it.playable })
        assertEquals(listOf("mkv", "mp4"), movies.map { it.containerExtension })
        assertEquals(listOf("Film", "No Ext"), movies.map { it.name })
    }

    @Test fun seriesInfoGivesSeasonsThenEpisodes() = runTest {
        val s = source()
        assertEquals(listOf("sercat:9"), s.path("series").map { it.id })
        val shows = s.path("series", "sercat:9")
        assertEquals(listOf("series:42"), shows.map { it.id })
        assertEquals(MediaNodeKind.SERIES, shows[0].kind)
        assertFalse(shows[0].playable)

        val seasons = s.children(shows[0], 0).items
        assertEquals(listOf("season:42:1", "season:42:2"), seasons.map { it.id })
        assertEquals(listOf(1, 2), seasons.map { it.seasonNumber })
        assertTrue(seasons.all { it.kind == MediaNodeKind.SEASON && !it.playable })
        assertEquals("Season 1", seasons[0].name)

        val one = s.children(seasons[0], 0).items
        assertEquals(listOf("ep:501.mp4", "ep:502.mp4"), one.map { it.id })
        assertEquals(listOf(1, 1), one.map { it.seasonNumber })
        assertEquals(listOf(1, 2), one.map { it.episodeNumber })
        assertEquals(listOf(1_200_000L, 1_300_000L), one.map { it.durationMillis })
        assertTrue(one.all { it.kind == MediaNodeKind.EPISODE && it.playable && it.seriesName == "Show" })
        val two = s.children(seasons[1], 0).items
        assertEquals(listOf("ep:601.mkv"), two.map { it.id })
        assertEquals(0L, two[0].durationMillis)
        assertEquals("mkv", two[0].containerExtension)

        assertEquals(1, requests.count { it == "get_series_info" })
    }

    @Test fun seriesOpenRefetchesAndSeasonsUseIt() = runTest {
        val s = source()
        val show = node("series:42", MediaNodeKind.SERIES, "Show")
        val seasons = s.children(show, 0).items
        s.children(seasons[0], 0)
        s.children(seasons[1], 0)
        assertEquals(1, requests.count { it == "get_series_info" })
        // Opening (or refreshing) the series asks the panel again; its seasons then read that copy.
        val again = s.children(show, 0).items
        s.children(again[0], 0)
        assertEquals(2, requests.count { it == "get_series_info" })
    }

    @Test fun emptySeriesInfoIsNotCached() = runTest {
        val s = source()
        val show = node("series:42", MediaNodeKind.SERIES, "Show")
        bodyOverride = "{}"
        assertEquals(emptyList(), s.children(show, 0).items)
        // A season opened from an older list must not be stuck on the empty reply.
        bodyOverride = null
        val episodes = s.children(node("season:42:1", MediaNodeKind.SEASON).copy(seriesName = "Show"), 0).items
        assertEquals(listOf("ep:501.mp4", "ep:502.mp4"), episodes.map { it.id })
        assertEquals(2, requests.count { it == "get_series_info" })
    }

    @Test fun failedPositionsReadStillListsItems() = runTest {
        resume.failPositions = true
        val movies = source().path("vod", "vodcat:3")
        assertEquals(listOf("vod:11.mkv", "vod:12.mp4"), movies.map { it.id })
        assertTrue(movies.all { it.positionMillis == 0L })
    }

    @Test fun pagesLargeCategory() = runTest {
        val s = source()
        val big = s.path("vod").first { it.id == "vodcat:big" }
        val pages = listOf(0, 100, 200).map { s.children(big, it) }
        assertEquals(listOf(100, 100, 50), pages.map { it.items.size })
        assertTrue(pages.all { it.total == 250 })
        val ids = pages.flatMap { p -> p.items.map { it.id } }
        assertEquals(250, ids.toSet().size)
        assertEquals(0, s.children(big, 250).items.size)
    }

    @Test fun queueBuildsSingleCandidateUrls() = runTest {
        val s = source()
        val movies = s.path("vod", "vodcat:3")
        val (entries, index) = assertNotNull(s.queue(movies, movies[0]))
        assertEquals(0, index)
        assertEquals(listOf("http://127.0.0.1:9/movie/u/p/11.mkv"), entries[0].candidates)
        assertEquals(listOf("http://127.0.0.1:9/movie/u/p/12.mp4"), entries[1].candidates)
        assertEquals(listOf("vod:11.mkv", "vod:12.mp4"), entries.map { it.itemId })
        assertEquals(listOf("psid1", "psid2"), entries.map { it.playSessionId })
        assertTrue(entries.all { it.playlistId == "pl" })

        val episodes = s.path("series", "sercat:9", "series:42", "season:42:1")
        val (eps, epIndex) = assertNotNull(s.queue(episodes.reversed(), episodes[1]))
        assertEquals(1, epIndex)
        assertEquals(listOf("http://127.0.0.1:9/series/u/p/501.mp4"), eps[0].candidates)
        assertEquals(listOf("http://127.0.0.1:9/series/u/p/502.mp4"), eps[1].candidates)
        assertEquals(1_300_000L, eps[1].durationMillis)
        assertEquals("One Two", eps[1].title)

        // A Continue watching node plays from its id alone.
        resume.rows["ep:601.mkv"] = Triple("Two One", 90_000L, 0L)
        val cw = s.root().continueWatching.single()
        val (cwEntries, cwIndex) = assertNotNull(s.queue(listOf(cw), cw))
        assertEquals(0, cwIndex)
        assertEquals(listOf("http://127.0.0.1:9/series/u/p/601.mkv"), cwEntries.single().candidates)
        assertEquals(90_000L, cwEntries.single().startMillis)

        assertNull(s.queue(movies, node("vod:99.mp4", MediaNodeKind.MOVIE)))
        account = null
        assertNull(s.queue(movies, movies[0]))
    }

    @Test fun itemIdsRoundTrip() {
        assertEquals("vod:11.mkv", XtreamItemId.movie("11", "mkv"))
        assertEquals("vod:11.mp4", XtreamItemId.movie("11", null))
        assertEquals("vod:11.mp4", XtreamItemId.movie("11", " "))
        assertEquals("ep:7.MKV", XtreamItemId.episode("7", ".MKV"))
        assertEquals(XtreamItemId(XtreamItemId.Kind.MOVIE, "11", "mkv"), XtreamItemId.parse("vod:11.mkv"))
        assertEquals(XtreamItemId(XtreamItemId.Kind.EPISODE, "a.b", "ts"), XtreamItemId.parse("ep:a.b.ts"))
        assertNull(XtreamItemId.parse("vod:11"))
        assertNull(XtreamItemId.parse("vod:.mkv"))
        assertNull(XtreamItemId.parse("vodcat:3"))
        assertNull(XtreamItemId.parse("series:42"))
        assertNull(XtreamItemId.parse("bogus"))
    }

    @Test fun nodesCarryLocalPosition() = runTest {
        resume.rows["vod:11.mkv"] = Triple("Film", 60_000L, 7_200_000L)
        resume.rows["vod:12.mp4"] = Triple("No Ext", 3_000L, 0L)
        resume.rows["ep:501.mp4"] = Triple("One One", 1_195_000L, 0L)
        resume.rows["ep:502.mp4"] = Triple("One Two", 400_000L, 0L)
        val s = source()
        val movies = s.path("vod", "vodcat:3")
        assertEquals(listOf(60_000L, 0L), movies.map { it.positionMillis })
        assertEquals(listOf(7_200_000L, 0L), movies.map { it.durationMillis })
        val episodes = s.path("series", "sercat:9", "series:42", "season:42:1")
        // 501 is within 15 s of the panel's duration, so it starts over.
        assertEquals(listOf(0L, 400_000L), episodes.map { it.positionMillis })
        assertEquals(listOf(1_200_000L, 1_300_000L), episodes.map { it.durationMillis })
    }

    @Test fun accountRejectedMapsToAccountRejected() = runTest {
        val s = source()
        assertFalse(s.supportsSignInAgain)
        assertEquals(MediaServerError.FAILED, s.signInAgain("x"))
        val movies = node("vod", MediaNodeKind.LIBRARY)

        status = HttpStatusCode.Unauthorized
        assertEquals(MediaServerError.ACCOUNT_REJECTED, s.error(failure { s.children(movies, 0) }))
        status = HttpStatusCode.Forbidden
        assertEquals(MediaServerError.ACCOUNT_REJECTED, s.error(failure { s.children(movies, 0) }))
        status = HttpStatusCode.OK
        bodyOverride = """{"user_info":{"auth":0}}"""
        assertEquals(MediaServerError.ACCOUNT_REJECTED, s.error(failure { s.children(movies, 0) }))
        bodyOverride = null
        status = HttpStatusCode.InternalServerError
        assertEquals(MediaServerError.FAILED, s.error(failure { s.children(movies, 0) }))
        status = HttpStatusCode.OK
        bodyOverride = "{not json"
        assertEquals(MediaServerError.FAILED, s.error(failure { s.children(movies, 0) }))
        bodyOverride = null
        unreachable = true
        assertEquals(MediaServerError.UNREACHABLE, s.error(failure { s.children(movies, 0) }))
        unreachable = false
        account = null
        assertEquals(MediaServerError.ACCOUNT_REJECTED, s.error(failure { s.children(movies, 0) }))
        assertEquals(MediaServerError.FAILED, s.error(IllegalStateException("x")))
    }

    @Test fun nothingLeaks() = runTest {
        account = XtreamAccount("http://secret-host:8080", "alice-user", "hunter2-pass")
        resume.rows["vod:11.mkv"] = Triple("Film", 60_000L, 0L)
        val s = source()
        val texts = mutableListOf(s.toString())
        val root = s.root()
        texts += root.toString()
        val movies = s.path("vod", "vodcat:3")
        val episodes = s.path("series", "sercat:9", "series:42", "season:42:1")
        texts += movies.toString()
        texts += episodes.toString()
        texts += s.queue(movies, movies[0]).toString()
        texts += s.queue(episodes, episodes[0]).toString()
        val parent = node("vod", MediaNodeKind.LIBRARY)
        for (setup in listOf<() -> Unit>(
            { status = HttpStatusCode.Unauthorized },
            { status = HttpStatusCode.OK; bodyOverride = "<html>secret-host hunter2-pass" },
            { bodyOverride = null; unreachable = true },
            { unreachable = false; account = null },
        )) {
            setup()
            val e = failure { s.children(parent, 0) }
            texts += e.toString()
            texts += e.message.orEmpty()
            texts += e.cause.toString()
            texts += s.error(e).toString()
        }
        for (t in texts) {
            for (secret in listOf("secret-host", "alice-user", "hunter2-pass")) {
                assertFalse(t.contains(secret), "leaked $secret")
            }
        }
    }

    @Test fun oneSourcePerPlaylistKeepsSeriesCache() = runTest {
        val playlist = Playlist(
            id = "pl", name = "Panel", sourceType = SourceType.XTREAM, xtreamServerUrl = "http://127.0.0.1:9",
            xtreamUsername = "u", xtreamPassword = "p", createdAt = 0, updatedAt = 0,
        )
        val playlists = FakePlaylistRepository(listOf(playlist))
        var built = 0
        val sources = DefaultLibrarySources(
            playlists = playlists,
            mediaServer = { fail("not a media server") },
            xtream = { id -> built++; XtreamLibrarySource(id, { account }, api, resume) },
        )
        // The car loads each level with its own lookup.
        val series = assertNotNull(sources.forPlaylist("pl")).children(node("series:42", MediaNodeKind.SERIES, "Show"), 0)
        val season = series.items.first()
        assertNotNull(sources.forPlaylist("pl")).children(season, 0)
        assertEquals(1, requests.count { it == "get_series_info" })
        val first = sources.forPlaylist("pl")
        assertSame(first, sources.forPlaylist("pl"))
        assertEquals(1, built)

        // Changed credentials drop the cached source (and its series cache).
        playlists.upsertPlaylist(playlist.copy(xtreamUsername = "u2"))
        val second = sources.forPlaylist("pl")
        assertNotSame(first, second)
        assertEquals(2, built)
        assertSame(second, sources.forPlaylist("pl"))
        playlists.upsertPlaylist(playlist.copy(xtreamUsername = "u2", xtreamPassword = "p2"))
        assertNotSame(second, sources.forPlaylist("pl"))

        // A deleted playlist has no source; one re-added under that id starts fresh.
        playlists.deletePlaylist("pl")
        assertNull(sources.forPlaylist("pl"))
        playlists.upsertPlaylist(playlist)
        assertNotSame(first, sources.forPlaylist("pl"))
        assertEquals(4, built)
    }

    private suspend fun failure(block: suspend () -> Unit): Exception {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return e
        }
        fail("expected a failure")
    }

    /** title, position, duration per item id; newest last-inserted first like the real table. */
    private class FakeResume : XtreamResumeRepository {
        val rows = linkedMapOf<String, Triple<String, Long, Long>>()
        var failPositions = false

        override suspend fun save(playlistId: String, itemId: String, title: String, positionMillis: Long, durationMillis: Long) {
            val stored = rows[itemId]?.third ?: 0L
            rows[itemId] = Triple(title, positionMillis, maxOf(stored, durationMillis))
        }

        override suspend fun positions(playlistId: String): Map<String, Pair<Long, Long>> =
            if (failPositions) throw IllegalStateException("db closed") else if (playlistId == "pl") rows.mapValues { (_, v) -> v.second to v.third } else emptyMap()

        override suspend fun continueWatching(playlistId: String, limit: Int): List<XtreamResumeRow> =
            if (playlistId != "pl") emptyList() else rows.entries
                .filter { (_, v) -> resumeFrom(v.second, v.third) > 0 }
                .take(limit)
                .map { (id, v) -> XtreamResumeRow(id, v.first, v.second, v.third) }
    }
}
