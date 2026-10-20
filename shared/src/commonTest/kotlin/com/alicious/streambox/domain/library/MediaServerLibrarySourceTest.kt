package com.alicious.streambox.domain.library

import com.alicious.streambox.data.mediaserver.MediaServerApi
import com.alicious.streambox.data.mediaserver.MediaServerError
import com.alicious.streambox.data.mediaserver.MediaServerUrls
import com.alicious.streambox.domain.mediaserver.MediaNode
import com.alicious.streambox.domain.mediaserver.MediaNodeKind
import com.alicious.streambox.domain.mediaserver.MediaServerAccounts
import com.alicious.streambox.domain.mediaserver.MediaServerConnection
import com.alicious.streambox.domain.model.MediaServerKind
import com.alicious.streambox.domain.model.Playlist
import com.alicious.streambox.domain.model.SourceType
import com.alicious.streambox.fakes.FakePlaylistRepository
import com.alicious.streambox.fakes.FakeSettingsRepository
import com.alicious.streambox.platform.InMemorySecretStore
import com.alicious.streambox.platform.mediaServerTokenKey
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

class MediaServerLibrarySourceTest {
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

    private fun item(id: String, type: String, name: String = id, season: Int? = null, episode: Int? = null) =
        buildString {
            append("""{"Id":"$id","Name":"$name","Type":"$type","RunTimeTicks":${1_800_000L * 10_000}""")
            if (season != null) append(""","ParentIndexNumber":$season""")
            if (episode != null) append(""","IndexNumber":$episode""")
            append(""","UserData":{"PlaybackPositionTicks":0}}""")
        }

    private fun page(items: List<String>) = """{"Items":[${items.joinToString(",")}],"TotalRecordCount":${items.size}}"""

    private val client = HttpClient(
        MockEngine { request ->
            val path = request.url.encodedPath
            val body = when {
                path.endsWith("/Users/u1/Views") ->
                    page(listOf(item("shows", "CollectionFolder", "Shows"), item("movies", "CollectionFolder", "Movies")))
                path.endsWith("/Users/u1/Items/Resume") -> page(listOf(item("e9", "Episode", "Later", 2, 1)))
                path.endsWith("/Users/u1/Items") -> when (request.url.parameters["ParentId"]) {
                    // The server ignores SortBy here: the episodes come back out of order.
                    "s1" -> page(listOf(item("e3", "Episode", "Three", 1, 3), item("e1", "Episode", "One", 1, 1), item("e2", "Episode", "Two", 1, 2)))
                    else -> page(emptyList())
                }
                else -> ""
            }
            respond(body, itemsStatus, headersOf(HttpHeaders.ContentType, "application/json"))
        },
    ) { expectSuccess = false }

    private val api = MediaServerApi(client, appVersion = "1.0", deviceName = "Test")
    private val accounts = MediaServerAccounts(api, repository, secrets, settings, clock = { 0L })

    private fun season(id: String) = MediaNode(
        id = id, name = id, kind = MediaNodeKind.SEASON, playable = false, positionMillis = 0, durationMillis = 0,
        seasonNumber = null, episodeNumber = null, seriesName = null,
    )

    @Test fun rootChildrenQueueMatchP22() = runTest {
        secrets.set(mediaServerTokenKey("srv"), "tok")
        var n = 0
        val source: LibrarySource = MediaServerLibrarySource("srv", accounts, api, newPlaySessionId = { "psid${++n}" })
        assertTrue(source.supportsSignInAgain)

        val root = source.root()
        assertEquals(listOf("e9"), root.continueWatching.map { it.id })
        assertEquals(listOf("shows", "movies"), root.items.map { it.id })

        val episodes = source.children(season("s1"), startIndex = 0)
        assertEquals(listOf("e1", "e2", "e3"), episodes.items.map { it.id })
        assertEquals(3, episodes.total)

        // The connection is read for every queue call, so a token replaced after browsing is used at once.
        secrets.set(mediaServerTokenKey("srv"), "tok2")
        val (entries, index) = source.queue(episodes.items, episodes.items[1])!!
        assertEquals(1, index)
        val connection = MediaServerConnection(MediaServerKind.JELLYFIN, "http://127.0.0.1:8096", "u1", "tok2", "dev1")
        assertEquals(listOf("e1", "e2", "e3"), entries.map { it.itemId })
        entries.forEach { entry ->
            assertEquals("srv", entry.playlistId)
            assertEquals(
                listOf(
                    MediaServerUrls.direct(connection, entry.itemId),
                    MediaServerUrls.transcode(connection, entry.itemId, entry.playSessionId),
                ),
                entry.candidates,
            )
        }
        assertEquals(listOf("psid1", "psid2", "psid3"), entries.map { it.playSessionId })
        assertNull(source.queue(episodes.items, season("s1")))

        itemsStatus = HttpStatusCode.Unauthorized
        val failure = try {
            source.children(season("s1"), startIndex = 0)
            fail("a 401 must fail")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            e
        }
        assertEquals(MediaServerError.SIGN_IN_AGAIN, source.error(failure))

        // No token at all also asks to sign in again, without a request.
        secrets.remove(mediaServerTokenKey("srv"))
        itemsStatus = HttpStatusCode.OK
        val signedOut = try {
            source.root()
            fail("no token must fail")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            e
        }
        assertEquals(MediaServerError.SIGN_IN_AGAIN, source.error(signedOut))
        assertNull(source.queue(episodes.items, episodes.items[0]))
    }
}
