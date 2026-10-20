package com.alicious.streambox.domain.mediaserver

import app.cash.sqldelight.driver.native.inMemoryDriver
import com.alicious.streambox.data.mediaserver.MediaServerApi
import com.alicious.streambox.data.mediaserver.MediaServerError
import com.alicious.streambox.data.repository.SqlDelightPlaylistRepository
import com.alicious.streambox.data.repository.SqlDelightSettingsRepository
import com.alicious.streambox.db.StreamBoxDatabase
import com.alicious.streambox.domain.model.MediaServerKind
import com.alicious.streambox.domain.model.SourceType
import com.alicious.streambox.domain.repository.PlaylistRepository
import app.cash.sqldelight.db.QueryResult
import com.alicious.streambox.platform.SecretStore
import com.alicious.streambox.platform.SecretStoreWriteException
import com.alicious.streambox.platform.mediaServerTokenKey
import io.ktor.client.HttpClient
import com.alicious.streambox.fakes.mockEngineOn
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MediaServerAccountsTest {
    private val testDispatcher = StandardTestDispatcher()
    private val driver = inMemoryDriver(StreamBoxDatabase.Schema)
    private val database = StreamBoxDatabase(driver)
    private val events = mutableListOf<String>()
    private val repository = RecordingRepository(SqlDelightPlaylistRepository(database), events)
    private val settings = SqlDelightSettingsRepository(database)
    private val secrets = RecordingSecrets(events)
    private val requests = mutableListOf<HttpRequestData>()

    /** Default fake: a Jellyfin server named "Den" that accepts demo / s3cret-pw. */
    private var handler: suspend (HttpRequestData) -> Pair<HttpStatusCode, String> = { request ->
        val path = request.url.encodedPath
        when {
            path.endsWith("/System/Info/Public") ->
                HttpStatusCode.OK to """{"ProductName":"Jellyfin Server","ServerName":"Den"}"""
            path.endsWith("/Users/AuthenticateByName") ->
                HttpStatusCode.OK to """{"User":{"Id":"user-1","Name":"demo"},"AccessToken":"token-1"}"""
            path.endsWith("/Sessions/Logout") -> HttpStatusCode.NoContent to ""
            else -> HttpStatusCode.NotFound to ""
        }
    }

    private val api = MediaServerApi(
        HttpClient(
            mockEngineOn(testDispatcher) { request ->
                requests += request
                if (request.url.encodedPath.endsWith("/Sessions/Logout")) events += "logout"
                val (status, body) = handler(request)
                respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))
            },
        ) { expectSuccess = false },
        appVersion = "1.0",
        deviceName = "Test",
    )

    private var nextId = 0
    private val accounts = MediaServerAccounts(
        api = api,
        repository = repository,
        secrets = secrets,
        settings = settings,
        clock = { 42L },
        newId = { "p${nextId++}" },
    )

    private val password = "s3cret-pw"

    @Test fun addStoresTokenOnly() = runTest(testDispatcher) {
        val result = accounts.add("http://192.168.1.5:8096/", "demo", password)

        val id = assertIs<AddResult.Added>(result).playlistId
        val playlist = assertNotNull(repository.getPlaylist(id))
        assertEquals(SourceType.MEDIA_SERVER, playlist.sourceType)
        assertEquals("Den", playlist.name)
        assertEquals(MediaServerKind.JELLYFIN, playlist.mediaServerKind)
        assertEquals("http://192.168.1.5:8096", playlist.mediaServerUrl)
        assertEquals("user-1", playlist.mediaServerUserId)
        assertEquals("demo", playlist.mediaServerUserName)
        assertNull(playlist.xtreamPassword)
        assertEquals("token-1", secrets.get(mediaServerTokenKey(id)))
        assertNoPasswordStored()
    }

    @Test fun passwordNeverStored() = runTest(testDispatcher) {
        handler = { request ->
            if (request.url.encodedPath.endsWith("/System/Info/Public")) {
                HttpStatusCode.OK to """{"ProductName":"Emby Server","ServerName":"Den"}"""
            } else {
                HttpStatusCode.Unauthorized to ""
            }
        }

        val result = accounts.add("http://192.168.1.5:8096", "demo", password)

        assertEquals(AddResult.Failed(MediaServerError.WRONG_CREDENTIALS), result)
        assertTrue(repository.observePlaylists().first().isEmpty())
        assertTrue(secrets.keys.isEmpty())
        assertNoPasswordStored()
    }

    @Test fun addMapsErrors() = runTest(testDispatcher) {
        // /System/Info/Public answering 401 means "not a server"; the sign-in 401 means wrong credentials.
        handler = { request ->
            if (request.url.encodedPath.endsWith("/System/Info/Public")) {
                HttpStatusCode.OK to """{"ProductName":"Jellyfin Server","ServerName":"Den"}"""
            } else {
                HttpStatusCode.Unauthorized to ""
            }
        }
        assertEquals(AddResult.Failed(MediaServerError.WRONG_CREDENTIALS), accounts.add("http://h:8096", "demo", "x"))

        handler = { HttpStatusCode.OK to """{"ProductName":"Plex Media Server","ServerName":"P"}""" }
        assertEquals(AddResult.Failed(MediaServerError.NOT_A_SERVER), accounts.add("http://h:8096", "demo", "x"))

        handler = { throw IOException("Failed to connect to http://h:8096") }
        assertEquals(AddResult.Failed(MediaServerError.UNREACHABLE), accounts.add("http://h:8096", "demo", "x"))

        assertEquals(AddResult.Failed(MediaServerError.UNREACHABLE), accounts.add("ftp://h", "demo", "x"))
        assertTrue(repository.observePlaylists().first().isEmpty())
    }

    @Test fun connectionNullWhenTokenOrPlaylistMissing() = runTest(testDispatcher) {
        assertNull(accounts.connection("nope"))
        val id = (accounts.add("http://h:8096", "demo", password) as AddResult.Added).playlistId

        val connection = assertNotNull(accounts.connection(id))
        assertEquals(MediaServerKind.JELLYFIN, connection.kind)
        assertEquals("http://h:8096", connection.baseUrl)
        assertEquals("user-1", connection.userId)
        assertEquals("token-1", connection.token)
        assertEquals(accounts.deviceId(), connection.deviceId)

        secrets.remove(mediaServerTokenKey(id))
        assertNull(accounts.connection(id))
    }

    @Test fun signInAgainReplacesToken() = runTest(testDispatcher) {
        val id = (accounts.add("http://h:8096", "demo", password) as AddResult.Added).playlistId
        handler = { HttpStatusCode.OK to """{"User":{"Id":"user-1","Name":"demo"},"AccessToken":"token-2"}""" }

        assertNull(accounts.signInAgain(id, "new-pw"))
        assertEquals("token-2", secrets.get(mediaServerTokenKey(id)))
        val signIn = requests.last()
        assertTrue(signIn.url.encodedPath.endsWith("/Users/AuthenticateByName"))

        handler = { HttpStatusCode.Unauthorized to "" }
        assertEquals(MediaServerError.WRONG_CREDENTIALS, accounts.signInAgain(id, "bad"))
        assertEquals("token-2", secrets.get(mediaServerTokenKey(id)))
        assertEquals(MediaServerError.FAILED, accounts.signInAgain("missing", "x"))
    }

    @Test fun removeLogsOutThenDeletesSecretAndPlaylist() = runTest(testDispatcher) {
        val id = (accounts.add("http://h:8096", "demo", password) as AddResult.Added).playlistId
        events.clear()

        accounts.remove(id)

        assertEquals(listOf("logout", "secret", "playlist"), events)
        assertNull(repository.getPlaylist(id))
        assertNull(secrets.get(mediaServerTokenKey(id)))
    }

    @Test fun removeStillDeletesWhenLogoutFails() = runTest(testDispatcher) {
        val id = (accounts.add("http://h:8096", "demo", password) as AddResult.Added).playlistId
        handler = { HttpStatusCode.InternalServerError to "" }

        accounts.remove(id)

        assertNull(repository.getPlaylist(id))
        assertNull(secrets.get(mediaServerTokenKey(id)))
    }

    @Test fun removeStillDeletesWhenLogoutTimesOut() = runTest(testDispatcher) {
        val id = (accounts.add("http://h:8096", "demo", password) as AddResult.Added).playlistId
        handler = { awaitCancellation() }
        events.clear()

        accounts.remove(id)

        assertEquals(listOf("logout", "secret", "playlist"), events)
        assertNull(repository.getPlaylist(id))
        assertNull(secrets.get(mediaServerTokenKey(id)))
    }

    @Test fun deviceIdStable() = runTest(testDispatcher) {
        val first = accounts.deviceId()
        assertTrue(first.isNotBlank())
        assertEquals(first, accounts.deviceId())
        assertEquals(first, settings.getValue("media_server_device_id"))
        val again = MediaServerAccounts(api, repository, secrets, settings, clock = { 0L })
        assertEquals(first, again.deviceId())
    }

    @Test fun removeFinishesDeletesWhenCancelledMidway() = runTest(testDispatcher) {
        val id = (accounts.add("http://h:8096", "demo", password) as AddResult.Added).playlistId
        val gate = DeleteGate()
        repository.deleteGate = gate
        events.clear()

        val job = launch { accounts.remove(id) }
        gate.entered.await() // logged out, secret deleted, row delete in flight
        assertEquals(listOf("logout", "secret", "playlist"), events)
        job.cancel()
        gate.release.complete(Unit)
        job.join()

        assertNull(secrets.get(mediaServerTokenKey(id)))
        assertNull(repository.getPlaylist(id), "row left behind after cancellation")
    }

    @Test fun addFailsWithoutRowWhenSecretWriteFails() = runTest(testDispatcher) {
        val throwing = MediaServerAccounts(
            api = api,
            repository = repository,
            secrets = object : SecretStore {
                override fun get(key: String): String? = null
                override fun set(key: String, value: String) = throw SecretStoreWriteException("Keychain write failed (OSStatus -25299)")
                override fun remove(key: String) = Unit
            },
            settings = settings,
            clock = { 42L },
        )

        assertEquals(AddResult.Failed(MediaServerError.FAILED), throwing.add("http://h:8096", "demo", password))
        assertTrue(repository.observePlaylists().first().isEmpty())
    }

    private suspend fun assertNoPasswordStored() {
        repository.observePlaylists().first().forEach {
            assertFalse(it.toString().contains(password), "password in playlist row")
        }
        assertFalse(secrets.values.any { it.contains(password) }, "password in secret store")
        assertFalse(dumpDatabase().contains(password), "password somewhere in the database")
    }

    /** Every playlist row and every settings value, as stored. */
    private fun dumpDatabase(): String = buildString {
        database.playlistQueries.selectAll().executeAsList().forEach { append(it.toString()) }
        driver.executeQuery(
            identifier = null,
            sql = "SELECT key, value FROM app_setting",
            mapper = { cursor ->
                while (cursor.next().value) append(cursor.getString(0)).append('=').append(cursor.getString(1))
                QueryResult.Unit
            },
            parameters = 0,
        )
    }
}

/** Like [InMemorySecretStore], but its contents can be scanned and removals are recorded. */
private class RecordingSecrets(private val events: MutableList<String>) : SecretStore {
    private val map = mutableMapOf<String, String>()
    val keys: Set<String> get() = map.keys
    val values: Collection<String> get() = map.values
    override fun get(key: String): String? = map[key]
    override fun set(key: String, value: String) { map[key] = value }
    override fun remove(key: String) {
        events += "secret"
        map.remove(key)
    }
}

private class RecordingRepository(
    private val inner: PlaylistRepository,
    private val events: MutableList<String>,
) : PlaylistRepository by inner {
    /** When set, the row delete waits for the gate first, as a slow database would. */
    var deleteGate: DeleteGate? = null

    override suspend fun deletePlaylist(id: String) {
        events += "playlist"
        deleteGate?.let { gate ->
            gate.entered.complete(Unit)
            gate.release.await()
        }
        inner.deletePlaylist(id)
    }
}

private class DeleteGate {
    val entered = CompletableDeferred<Unit>()
    val release = CompletableDeferred<Unit>()
}
