package com.alicious.streambox.presentation.screens.library

import com.alicious.streambox.data.mediaserver.MediaServerApi
import com.alicious.streambox.data.mediaserver.MediaServerError
import com.alicious.streambox.data.mediaserver.MediaServerUrls
import com.alicious.streambox.domain.library.LibrarySources
import com.alicious.streambox.domain.library.MediaServerLibrarySource
import com.alicious.streambox.domain.library.XtreamLibrarySource
import com.alicious.streambox.domain.library.serverQueue
import com.alicious.streambox.data.xtream.XtreamAccount
import com.alicious.streambox.data.xtream.XtreamVodApi
import com.alicious.streambox.domain.repository.XtreamResumeRepository
import com.alicious.streambox.domain.repository.XtreamResumeRow
import com.alicious.streambox.presentation.screens.addsource.mediaServerErrorRes
import com.alicious.streambox.resources.Res
import com.alicious.streambox.resources.media_library_account_rejected
import com.alicious.streambox.domain.mediaserver.MediaNode
import com.alicious.streambox.domain.mediaserver.MediaNodeKind
import com.alicious.streambox.domain.mediaserver.MediaServerAccounts
import com.alicious.streambox.domain.mediaserver.MediaServerConnection
import com.alicious.streambox.domain.mediaserver.subtitle
import com.alicious.streambox.domain.model.MediaServerKind
import com.alicious.streambox.domain.model.Playlist
import com.alicious.streambox.domain.model.SourceType
import com.alicious.streambox.fakes.FakePlaylistRepository
import com.alicious.streambox.fakes.FakeSettingsRepository
import com.alicious.streambox.fakes.FakeStreamPlayer
import com.alicious.streambox.fakes.RecordingAnalytics
import com.alicious.streambox.fakes.mockEngineOn
import com.alicious.streambox.platform.InMemorySecretStore
import com.alicious.streambox.platform.mediaServerTokenKey
import com.alicious.streambox.player.PlaybackSession
import com.alicious.streambox.player.PlaybackState
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.io.IOException
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class MediaLibraryViewModelTest {
    private val testDispatcher = StandardTestDispatcher()
    private val requests = mutableListOf<HttpRequestData>()
    private var itemsStatus = HttpStatusCode.OK
    private var unreachable = false
    private var authStatus = HttpStatusCode.OK
    private var e2PositionMs = 120_000L
    private var resumeName = "Later"
    private val secrets = InMemorySecretStore()
    private val repository = FakePlaylistRepository(
        playlists = listOf(
            Playlist(
                id = "srv", name = "Den", sourceType = SourceType.MEDIA_SERVER,
                mediaServerKind = MediaServerKind.JELLYFIN, mediaServerUrl = "http://127.0.0.1:8096",
                mediaServerUserId = "u1", mediaServerUserName = "demo", createdAt = 0, updatedAt = 0,
            ),
        ),
    )
    private val settings = FakeSettingsRepository().apply { values[MediaServerAccounts.DEVICE_ID_KEY] = "dev1" }
    private val players = mutableListOf<FakeStreamPlayer>()

    private fun item(id: String, type: String, name: String = id, season: Int? = null, episode: Int? = null, positionMs: Long = 0) =
        buildString {
            append("""{"Id":"$id","Name":"$name","Type":"$type","RunTimeTicks":${1_800_000L * 10_000}""")
            if (season != null) append(""","ParentIndexNumber":$season""")
            if (episode != null) append(""","IndexNumber":$episode""")
            append(""","UserData":{"PlaybackPositionTicks":${positionMs * 10_000}}}""")
        }

    private fun page(items: List<String>, total: Int = items.size) =
        """{"Items":[${items.joinToString(",")}],"TotalRecordCount":$total}"""

    private val client = HttpClient(
        mockEngineOn(testDispatcher) { request ->
            requests += request
            if (unreachable) throw IOException("connect failed http://127.0.0.1:8096")
            val path = request.url.encodedPath
            val params = request.url.parameters
            val body = when {
                path.endsWith("/Users/AuthenticateByName") ->
                    """{"User":{"Id":"u1","Name":"demo"},"AccessToken":"tok2"}"""
                path.endsWith("/Users/u1/Views") ->
                    page(listOf(item("shows", "CollectionFolder", "Shows"), item("mixed", "CollectionFolder", "Mixed"), item("big", "CollectionFolder", "Big")))
                path.endsWith("/Users/u1/Items/Resume") ->
                    page(listOf(item("e9", "Episode", resumeName, season = 2, episode = 1, positionMs = 60_000)))
                path.endsWith("/Users/u1/Items") -> when (params["ParentId"]) {
                    "shows" -> page(listOf(item("show", "Series", "Show")))
                    "show" -> page(listOf(item("s1", "Season", "Season 1", episode = 1)))
                    "s1" -> page(listOf(item("e1", "Episode", "One", 1, 1), item("e2", "Episode", "Two", 1, 2)))
                    "mixed" -> page(
                        listOf(
                            item("e3", "Episode", "Three", 1, 3),
                            item("folder", "Folder", "Extras"),
                            item("e1", "Episode", "One", 1, 1),
                            item("e2", "Episode", "Two", 1, 2, positionMs = e2PositionMs),
                        ),
                    )
                    "big" -> {
                        val start = params["StartIndex"]!!.toInt()
                        val limit = params["Limit"]!!.toInt()
                        page((start until minOf(250, start + limit)).map { item("m$it", "Movie") }, total = 250)
                    }
                    "slow" -> {
                        delay(5_000)
                        page(listOf(item("slowItem", "Movie")))
                    }
                    "fast" -> page(listOf(item("fastItem", "Movie")))
                    else -> page(emptyList())
                }
                else -> ""
            }
            val status = if (path.endsWith("/Users/AuthenticateByName")) authStatus else itemsStatus
            respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))
        },
    ) { expectSuccess = false }

    @AfterTest fun tearDown() = Dispatchers.resetMain()

    private val api = MediaServerApi(client, appVersion = "1.0", deviceName = "Test")
    private val accounts = MediaServerAccounts(api, repository, secrets, settings, clock = { 0L })

    private fun TestScope.session() = PlaybackSession(
        createPlayer = { FakeStreamPlayer().also { players += it } },
        repository = repository,
        settingsRepository = settings,
        analytics = RecordingAnalytics(),
        scope = CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler)),
    )

    private fun TestScope.model(session: PlaybackSession = session()): MediaLibraryViewModel {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        var n = 0
        return MediaLibraryViewModel(
            playlistId = "srv",
            sources = LibrarySources { id -> MediaServerLibrarySource(id, accounts, api, newPlaySessionId = { "psid${++n}" }) },
            session = session,
            playlists = repository,
        ).also { advanceUntilIdle() }
    }

    private fun node(id: String, kind: MediaNodeKind, name: String = id) = MediaNode(
        id = id, name = name, kind = kind, playable = false, positionMillis = 0, durationMillis = 0,
        seasonNumber = null, episodeNumber = null, seriesName = null,
    )

    private suspend fun signIn() = secrets.set(mediaServerTokenKey("srv"), "tok")

    @Test fun rootShowsContinueWatchingAndLibraries() = runTest(testDispatcher) {
        signIn()
        val vm = model()
        val ui = vm.ui.value
        assertEquals("Den", ui.title)
        assertTrue(ui.path.isEmpty())
        assertEquals(listOf("e9"), ui.continueWatching.map { it.id })
        assertEquals(listOf("shows", "mixed", "big"), ui.items.map { it.id })
        assertFalse(ui.loading)
        assertNull(ui.error)
        assertFalse(ui.signInRequired)
        assertFalse(vm.back())
    }

    @Test fun openSeriesThenSeasonShowsEpisodes() = runTest(testDispatcher) {
        signIn()
        val vm = model()
        vm.open(vm.ui.value.items.first { it.id == "shows" })
        advanceUntilIdle()
        vm.open(vm.ui.value.items.single())
        advanceUntilIdle()
        assertEquals("Show", vm.ui.value.title)
        vm.open(vm.ui.value.items.single())
        advanceUntilIdle()
        val ui = vm.ui.value
        assertEquals(listOf("shows", "show", "s1"), ui.path.map { it.id })
        assertEquals("Season 1", ui.title)
        assertEquals(listOf("e1", "e2"), ui.items.map { it.id })
        assertEquals("S1 · E2", ui.items[1].subtitle)
        assertTrue(ui.continueWatching.isEmpty())

        assertTrue(vm.back())
        advanceUntilIdle()
        assertEquals(listOf("shows", "show"), vm.ui.value.path.map { it.id })
        assertEquals(listOf("s1"), vm.ui.value.items.map { it.id })
        assertTrue(vm.back())
        assertTrue(vm.back())
        advanceUntilIdle()
        assertTrue(vm.ui.value.path.isEmpty())
        assertEquals(listOf("e9"), vm.ui.value.continueWatching.map { it.id })
        assertEquals(3, vm.ui.value.items.size)
        assertFalse(vm.back())
    }

    @Test fun loadMoreAppendsNextPage() = runTest(testDispatcher) {
        signIn()
        val vm = model()
        vm.open(vm.ui.value.items.first { it.id == "big" })
        advanceUntilIdle()
        assertEquals(100, vm.ui.value.items.size)
        assertEquals(250, vm.ui.value.total)
        vm.loadMore()
        advanceUntilIdle()
        vm.loadMore()
        advanceUntilIdle()
        val ids = vm.ui.value.items.map { it.id }
        assertEquals(250, ids.size)
        assertEquals(250, ids.toSet().size)
        val calls = requests.size
        vm.loadMore()
        advanceUntilIdle()
        assertEquals(calls, requests.size)
    }

    @Test fun playBuildsOrderedQueue() = runTest(testDispatcher) {
        signIn()
        val session = session()
        val vm = model(session)
        vm.open(vm.ui.value.items.first { it.id == "mixed" })
        advanceUntilIdle()
        val tapped = vm.ui.value.items.first { it.id == "e2" }

        val connection = MediaServerConnection(MediaServerKind.JELLYFIN, "http://127.0.0.1:8096", "u1", "tok", "dev1")
        var n = 0
        val (entries, index) = serverQueue("srv", connection, vm.ui.value.items, tapped) { "psid${++n}" }!!
        assertEquals(listOf("e1", "e2", "e3"), entries.map { it.itemId })
        assertEquals(1, index)
        entries.forEach { entry ->
            assertEquals(
                listOf(
                    MediaServerUrls.direct(connection, entry.itemId),
                    MediaServerUrls.transcode(connection, entry.itemId, entry.playSessionId),
                ),
                entry.candidates,
            )
            assertEquals("srv", entry.playlistId)
        }
        assertEquals(120_000L, entries[1].startMillis)
        assertEquals(1_800_000L, entries[1].durationMillis)
        assertEquals("Two", entries[1].title)

        assertTrue(vm.play(tapped))
        assertEquals("e2", session.external.value?.serverItemId)
        assertTrue(session.hasPrevious.value)
        assertTrue(session.hasNext.value)
        assertEquals(MediaServerUrls.direct(connection, "e2"), players.last().mediaCalls.last().first)
        session.next()
        assertEquals("e3", session.external.value?.serverItemId)
        session.previous()
        session.previous()
        assertEquals("e1", session.external.value?.serverItemId)

        // The item that is already playing is adopted, not restarted.
        val calls = players.last().mediaCalls.size
        assertTrue(vm.play(vm.ui.value.items.first { it.id == "e1" }))
        assertEquals(calls, players.last().mediaCalls.size)

        assertFalse(vm.play(vm.ui.value.items.first { it.id == "folder" }))
    }

    @Test fun http401ShowsSignInAgain() = runTest(testDispatcher) {
        signIn()
        itemsStatus = HttpStatusCode.Unauthorized
        val vm = model()
        assertTrue(vm.ui.value.signInRequired)
        assertTrue(vm.ui.value.items.isEmpty())

        itemsStatus = HttpStatusCode.OK
        vm.onPasswordChange("s3cret")
        assertEquals("s3cret", vm.ui.value.password)
        vm.signInAgain()
        advanceUntilIdle()
        assertEquals("", vm.ui.value.password)
        assertFalse(vm.ui.value.signInRequired)
        assertEquals("tok2", secrets.get(mediaServerTokenKey("srv")))
        assertEquals(3, vm.ui.value.items.size)
        assertFalse(vm.ui.value.toString().contains("s3cret"))
    }

    @Test fun missingTokenShowsSignInAgain() = runTest(testDispatcher) {
        val vm = model()
        assertTrue(vm.ui.value.signInRequired)
        assertTrue(requests.isEmpty())
    }

    @Test fun wrongPasswordKeepsSignInAndClearsPassword() = runTest(testDispatcher) {
        signIn()
        itemsStatus = HttpStatusCode.Unauthorized
        val vm = model()
        authStatus = HttpStatusCode.Unauthorized
        vm.onPasswordChange("wrong")
        vm.signInAgain()
        advanceUntilIdle()
        assertTrue(vm.ui.value.signInRequired)
        assertEquals(MediaServerError.WRONG_CREDENTIALS, vm.ui.value.error)
        assertEquals("", vm.ui.value.password)
        assertEquals("tok", secrets.get(mediaServerTokenKey("srv")))
    }

    @Test fun unreachableShowsRetry() = runTest(testDispatcher) {
        signIn()
        val vm = model()
        vm.open(vm.ui.value.items.first { it.id == "shows" })
        advanceUntilIdle()
        unreachable = true
        vm.open(vm.ui.value.items.single())
        advanceUntilIdle()
        assertEquals(MediaServerError.UNREACHABLE, vm.ui.value.error)
        assertFalse(vm.ui.value.signInRequired)
        assertEquals(listOf("shows", "show"), vm.ui.value.path.map { it.id })

        unreachable = false
        vm.retry()
        advanceUntilIdle()
        assertNull(vm.ui.value.error)
        assertEquals(listOf("s1"), vm.ui.value.items.map { it.id })
        assertEquals(listOf("shows", "show"), vm.ui.value.path.map { it.id })
    }

    @Test fun staleResponseIgnored() = runTest(testDispatcher) {
        signIn()
        val vm = model()
        vm.open(node("slow", MediaNodeKind.FOLDER))
        vm.back()
        vm.open(node("fast", MediaNodeKind.FOLDER))
        advanceUntilIdle()
        assertEquals(listOf("fast"), vm.ui.value.path.map { it.id })
        assertEquals(listOf("fastItem"), vm.ui.value.items.map { it.id })
        assertFalse(vm.ui.value.loading)

        vm.back()
        vm.open(node("slow", MediaNodeKind.FOLDER))
        vm.open(node("fast", MediaNodeKind.FOLDER))
        advanceUntilIdle()
        assertEquals(listOf("slow", "fast"), vm.ui.value.path.map { it.id })
        assertEquals(listOf("fastItem"), vm.ui.value.items.map { it.id })
    }

    @Test fun refreshAfterPlaybackResumesFromNewPosition() = runTest(testDispatcher) {
        signIn()
        val session = session()
        val vm = model(session)
        vm.onScreenResumed() // the first resume is the screen opening: no reload
        val before = requests.size
        advanceUntilIdle()
        assertEquals(before, requests.size)

        vm.open(vm.ui.value.items.first { it.id == "mixed" })
        advanceUntilIdle()
        assertTrue(vm.play(vm.ui.value.items.first { it.id == "e2" }))
        session.stop()
        e2PositionMs = 300_000 // the server saved where playback stopped

        vm.onScreenResumed() // back from the player
        assertFalse(vm.ui.value.loading) // quiet: the list stays on screen
        assertEquals(4, vm.ui.value.items.size)
        advanceUntilIdle()
        val e2 = vm.ui.value.items.first { it.id == "e2" }
        assertEquals(300_000L, e2.positionMillis)

        assertTrue(vm.play(e2))
        val player = players.last()
        player.mutableState.value = PlaybackState.Ready
        assertEquals(300_000L, player.seeks.last())
    }

    @Test fun refreshAtRootReloadsContinueWatching() = runTest(testDispatcher) {
        signIn()
        val vm = model()
        val before = requests.size
        vm.refresh()
        advanceUntilIdle()
        val paths = requests.drop(before).map { it.url.encodedPath }
        assertTrue(paths.any { it.endsWith("/Items/Resume") })
        assertTrue(paths.any { it.endsWith("/Views") })
        assertEquals(listOf("e9"), vm.ui.value.continueWatching.map { it.id })
    }

    @Test fun doubleTapOpensOneLevel() = runTest(testDispatcher) {
        signIn()
        val vm = model()
        val shows = vm.ui.value.items.first { it.id == "shows" }
        vm.open(shows)
        vm.open(shows)
        advanceUntilIdle()
        assertEquals(listOf("shows"), vm.ui.value.path.map { it.id })
        assertTrue(vm.back())
        assertFalse(vm.back())
    }

    @Test fun backToRootRefetchesContinueWatching() = runTest(testDispatcher) {
        signIn()
        val vm = model()
        vm.open(vm.ui.value.items.first { it.id == "mixed" })
        advanceUntilIdle()
        resumeName = "Later, further on" // watched something while inside the library
        val before = requests.size

        assertTrue(vm.back())
        assertEquals(3, vm.ui.value.items.size) // the cached root shows at once
        assertFalse(vm.ui.value.loading)
        advanceUntilIdle()
        assertTrue(requests.drop(before).any { it.url.encodedPath.endsWith("/Items/Resume") })
        assertEquals("Later, further on", vm.ui.value.continueWatching.single().name)
    }

    @Test fun xtreamRejectedShowsTextNoSignIn() = runTest(testDispatcher) {
        val xtreamRequests = mutableListOf<HttpRequestData>()
        val xtreamClient = HttpClient(
            mockEngineOn(testDispatcher) { request ->
                xtreamRequests += request
                respond("", HttpStatusCode.Unauthorized, headersOf(HttpHeaders.ContentType, "application/json"))
            },
        ) { expectSuccess = false }
        val noResume = object : XtreamResumeRepository {
            override suspend fun save(playlistId: String, itemId: String, title: String, positionMillis: Long, durationMillis: Long) = Unit
            override suspend fun positions(playlistId: String): Map<String, Pair<Long, Long>> = emptyMap()
            override suspend fun continueWatching(playlistId: String, limit: Int): List<XtreamResumeRow> = emptyList()
        }
        repository.upsertPlaylist(
            Playlist(
                id = "xt", name = "Panel", sourceType = SourceType.XTREAM, xtreamServerUrl = "http://127.0.0.1:9",
                xtreamUsername = "alice", xtreamPassword = "hunter2", createdAt = 0, updatedAt = 0,
            ),
        )
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val vm = MediaLibraryViewModel(
            playlistId = "xt",
            sources = LibrarySources { id ->
                XtreamLibrarySource(id, { XtreamAccount("http://127.0.0.1:9", "alice", "hunter2") }, XtreamVodApi(xtreamClient), noResume)
            },
            session = session(),
            playlists = repository,
        )
        advanceUntilIdle()
        vm.open(vm.ui.value.items.first { it.id == XtreamLibrarySource.MOVIES_ID })
        advanceUntilIdle()

        val ui = vm.ui.value
        assertTrue(xtreamRequests.isNotEmpty())
        assertEquals(MediaServerError.ACCOUNT_REJECTED, ui.error)
        assertFalse(ui.signInRequired)
        assertEquals(Res.string.media_library_account_rejected, mediaServerErrorRes(ui.error!!))
        assertFalse(ui.toString().contains("hunter2"))
    }
}
