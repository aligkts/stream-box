package com.alicious.streambox.carplay

import com.alicious.streambox.data.mediaserver.MediaServerApi
import com.alicious.streambox.data.mediaserver.MediaServerUrls
import com.alicious.streambox.domain.library.LibrarySources
import com.alicious.streambox.domain.library.MediaServerLibrarySource
import com.alicious.streambox.domain.mediaserver.MediaNode
import com.alicious.streambox.domain.mediaserver.MediaNodeKind
import com.alicious.streambox.domain.mediaserver.MediaServerAccounts
import com.alicious.streambox.domain.mediaserver.MediaServerConnection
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
import com.alicious.streambox.player.PlaybackSurface
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class CarLibraryTest {
    private val testDispatcher = StandardTestDispatcher()
    private var itemsStatus = HttpStatusCode.OK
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

    private fun item(id: String, type: String, name: String = id, season: Int? = null, episode: Int? = null) =
        buildString {
            append("""{"Id":"$id","Name":"$name","Type":"$type","RunTimeTicks":${1_800_000L * 10_000}""")
            if (season != null) append(""","ParentIndexNumber":$season""")
            if (episode != null) append(""","IndexNumber":$episode""")
            append(""","UserData":{"PlaybackPositionTicks":0}}""")
        }

    private fun page(items: List<String>, total: Int = items.size) =
        """{"Items":[${items.joinToString(",")}],"TotalRecordCount":$total}"""

    private val client = HttpClient(
        mockEngineOn(testDispatcher) { request ->
            val path = request.url.encodedPath
            val params = request.url.parameters
            val body = when {
                path.endsWith("/Users/u1/Views") ->
                    page(listOf(item("shows", "CollectionFolder", "Shows"), item("movies", "CollectionFolder", "Movies")))
                path.endsWith("/Users/u1/Items/Resume") ->
                    page(listOf(item("e9", "Episode", "Later", season = 2, episode = 1), item("m1", "Movie", "Film")))
                path.endsWith("/Users/u1/Items") -> when (params["ParentId"]) {
                    "s1" -> page(
                        listOf(
                            item("e3", "Episode", "Three", 1, 3),
                            item("extras", "Folder", "Extras"),
                            item("e1", "Episode", "One", 1, 1),
                            item("e2", "Episode", "Two", 1, 2),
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
                    else -> page(emptyList())
                }
                else -> ""
            }
            respond(body, itemsStatus, headersOf(HttpHeaders.ContentType, "application/json"))
        },
    ) { expectSuccess = false }

    private val api = MediaServerApi(client, appVersion = "1.0", deviceName = "Test")
    private val accounts = MediaServerAccounts(api, repository, secrets, settings, clock = { 0L })

    private class Fixture(val library: CarLibrary, val session: PlaybackSession)

    private suspend fun TestScope.fixture(): Fixture {
        secrets.set(mediaServerTokenKey("srv"), "tok")
        val scope = CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler))
        val session = PlaybackSession(
            createPlayer = { FakeStreamPlayer().also { players += it } },
            repository = repository,
            settingsRepository = settings,
            analytics = RecordingAnalytics(),
            scope = scope,
        )
        var n = 0
        val sources = LibrarySources { id -> MediaServerLibrarySource(id, accounts, api, newPlaySessionId = { "psid${++n}" }) }
        return Fixture(CarLibrary(sources, session, scope), session)
    }

    private fun node(id: String, kind: MediaNodeKind) = MediaNode(
        id = id, name = id, kind = kind, playable = false, positionMillis = 0, durationMillis = 0,
        seasonNumber = null, episodeNumber = null, seriesName = null,
    )

    private fun TestScope.loadNow(library: CarLibrary, parent: MediaNode?): CarLibraryResult {
        val results = mutableListOf<CarLibraryResult>()
        library.load("srv", parent) { results += it }
        advanceUntilIdle()
        return results.single()
    }

    @Test fun rootListsContinueThenLibraries() = runTest(testDispatcher) {
        val f = fixture()
        val result = loadNow(f.library, parent = null)
        assertNull(result.error)
        assertEquals(listOf("e9", "m1", "shows", "movies"), result.items.map { it.id })
    }

    @Test fun playOrdersEpisodesAndUsesCarSurface() = runTest(testDispatcher) {
        val f = fixture()
        val items = loadNow(f.library, node("s1", MediaNodeKind.SEASON)).items
        assertEquals(listOf("e1", "e2", "e3", "extras"), items.map { it.id })

        f.library.play("srv", items, items.first { it.id == "e2" })
        advanceUntilIdle()
        val connection = MediaServerConnection(MediaServerKind.JELLYFIN, "http://127.0.0.1:8096", "u1", "tok", "dev1")
        assertEquals("e2", f.session.external.value?.serverItemId)
        assertEquals(PlaybackSurface.CAR, f.session.playbackSurface)
        assertEquals(MediaServerUrls.direct(connection, "e2"), players.last().mediaCalls.last().first)
        assertTrue(f.session.hasPrevious.value)
        assertTrue(f.session.hasNext.value)
        f.session.next()
        assertEquals("e3", f.session.external.value?.serverItemId)
        assertFalse(f.session.hasNext.value)

        // Re-tapping the playing item adopts it instead of restarting.
        val calls = players.last().mediaCalls.size
        f.library.play("srv", items, items.first { it.id == "e3" })
        advanceUntilIdle()
        assertEquals(calls, players.last().mediaCalls.size)

        // A Continue watching item at the root plays on its own.
        val root = loadNow(f.library, parent = null).items
        f.library.play("srv", root, root.first { it.id == "m1" })
        advanceUntilIdle()
        assertEquals("m1", f.session.external.value?.serverItemId)
        assertFalse(f.session.hasPrevious.value)
        assertFalse(f.session.hasNext.value)
    }

    @Test fun signInErrorIsFixedText() = runTest(testDispatcher) {
        val f = fixture()
        itemsStatus = HttpStatusCode.Unauthorized
        val result = loadNow(f.library, node("s1", MediaNodeKind.SEASON))
        assertEquals("Sign in again on your phone.", result.error)
        assertTrue(result.items.isEmpty())
        val text = result.toString()
        listOf("127.0.0.1", "tok", "u1", "http", "HTTP", "Exception", "401").forEach {
            assertFalse(text.contains(it), "result leaks $it")
        }
    }

    @Test fun otherErrorsAreFixedText() = runTest(testDispatcher) {
        val f = fixture()
        itemsStatus = HttpStatusCode.InternalServerError
        assertEquals("Something went wrong.", loadNow(f.library, node("s1", MediaNodeKind.SEASON)).error)
        secrets.remove(mediaServerTokenKey("srv"))
        itemsStatus = HttpStatusCode.OK
        assertEquals("Sign in again on your phone.", loadNow(f.library, null).error)
    }

    @Test fun levelIsCappedAt200() = runTest(testDispatcher) {
        val f = fixture()
        val result = loadNow(f.library, node("big", MediaNodeKind.LIBRARY))
        assertNull(result.error)
        assertEquals(200, result.items.size)
        assertEquals("m199", result.items.last().id)
    }

    @Test fun cancelStopsCallback() = runTest(testDispatcher) {
        val f = fixture()
        val results = mutableListOf<CarLibraryResult>()
        val handle = f.library.load("srv", node("slow", MediaNodeKind.FOLDER)) { results += it }
        handle.cancel()
        advanceUntilIdle()
        assertTrue(results.isEmpty())
    }

    @Test fun playReportsWhetherItPlaysOrAdopts() = runTest(testDispatcher) {
        val f = fixture()
        val items = loadNow(f.library, node("s1", MediaNodeKind.SEASON)).items
        val e2 = items.first { it.id == "e2" }

        assertFalse(f.library.play("srv", items, items.first { it.id == "extras" })) // a folder does not play
        assertFalse(f.library.play("srv", emptyList(), e2)) // not in the list it was tapped from
        advanceUntilIdle()
        assertNull(f.session.external.value)

        assertTrue(f.library.play("srv", items, e2))
        advanceUntilIdle()
        assertEquals("e2", f.session.external.value?.serverItemId)
        val calls = players.last().mediaCalls.size
        assertTrue(f.library.play("srv", items, e2)) // adopts the playing item
        advanceUntilIdle()
        assertEquals(calls, players.last().mediaCalls.size)
    }

    @Test fun playUsesTheCurrentTokenNotACachedOne() = runTest(testDispatcher) {
        val f = fixture()
        val items = loadNow(f.library, node("s1", MediaNodeKind.SEASON)).items
        secrets.set(mediaServerTokenKey("srv"), "tok2") // signed in again on the phone after the list loaded

        assertTrue(f.library.play("srv", items, items.first { it.id == "e2" }))
        advanceUntilIdle()
        val connection = MediaServerConnection(MediaServerKind.JELLYFIN, "http://127.0.0.1:8096", "u1", "tok2", "dev1")
        assertEquals(MediaServerUrls.direct(connection, "e2"), players.last().mediaCalls.last().first)
    }
}
