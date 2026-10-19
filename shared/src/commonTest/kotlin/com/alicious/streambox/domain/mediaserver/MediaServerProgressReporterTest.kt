package com.alicious.streambox.domain.mediaserver

import com.alicious.streambox.data.mediaserver.MediaServerApi
import com.alicious.streambox.domain.model.MediaServerKind
import com.alicious.streambox.domain.model.Playlist
import com.alicious.streambox.domain.model.SourceType
import com.alicious.streambox.fakes.FakePlaylistRepository
import com.alicious.streambox.fakes.FakeSettingsRepository
import com.alicious.streambox.platform.InMemorySecretStore
import com.alicious.streambox.platform.mediaServerTokenKey
import com.alicious.streambox.player.ServerEntry
import io.ktor.client.HttpClient
import com.alicious.streambox.fakes.mockEngineOn
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class MediaServerProgressReporterTest {
    private val testDispatcher = StandardTestDispatcher()
    private val requests = mutableListOf<HttpRequestData>()
    private var status = HttpStatusCode.NoContent

    private val api = MediaServerApi(
        HttpClient(mockEngineOn(testDispatcher) { request -> requests += request; respond("", status) }) { expectSuccess = false },
        appVersion = "1.0",
        deviceName = "Test",
    )
    private val secrets = InMemorySecretStore()
    private val repository = FakePlaylistRepository(
        listOf(
            Playlist(
                id = "s1", name = "Den", sourceType = SourceType.MEDIA_SERVER,
                mediaServerKind = MediaServerKind.JELLYFIN, mediaServerUrl = "http://h:8096",
                mediaServerUserId = "u1", mediaServerUserName = "demo", createdAt = 0, updatedAt = 0,
            ),
        ),
    )
    private val accounts = MediaServerAccounts(api, repository, secrets, FakeSettingsRepository(), clock = { 0L })

    private fun entry(playlistId: String = "s1") = ServerEntry(
        playlistId = playlistId, itemId = "item-9", title = "Ep", startMillis = 0, durationMillis = 0,
        playSessionId = "ps-1", candidates = emptyList(),
    )

    /** Not backgroundScope: advanceUntilIdle skips background work. Cancelled after each test. */
    private val reporterJob = Job()

    @AfterTest fun tearDown() = reporterJob.cancel()

    private fun reporter() = MediaServerProgressReporter(accounts, api, CoroutineScope(testDispatcher + reporterJob))

    private fun HttpRequestData.json() =
        Json.parseToJsonElement((body as OutgoingContent.ByteArrayContent).bytes().decodeToString()).jsonObject

    @Test fun startedPostsPlayingWithTicks() = runTest(testDispatcher) {
        secrets.set(mediaServerTokenKey("s1"), "tok")
        val reporter = reporter()

        reporter.started(entry(), positionMillis = 1_500)
        reporter.progress(entry(), positionMillis = 2_000, paused = true)
        reporter.stopped(entry(), positionMillis = 3_000)
        advanceUntilIdle()

        assertEquals(
            listOf("/Sessions/Playing", "/Sessions/Playing/Progress", "/Sessions/Playing/Stopped"),
            requests.map { it.url.encodedPath },
        )
        val start = requests.first()
        assertEquals(HttpMethod.Post, start.method)
        val body = start.json()
        assertEquals("15000000", body["PositionTicks"]!!.jsonPrimitive.content)
        assertEquals("item-9", body["ItemId"]!!.jsonPrimitive.content)
        assertEquals("ps-1", body["PlaySessionId"]!!.jsonPrimitive.content)
        assertEquals("true", requests[1].json()["IsPaused"]!!.jsonPrimitive.content)
    }

    @Test fun missingConnectionMakesNoRequest() = runTest(testDispatcher) {
        val reporter = reporter()

        reporter.started(entry(), 0) // no token stored
        reporter.started(entry(playlistId = "gone"), 0)
        advanceUntilIdle()

        assertTrue(requests.isEmpty())
    }

    @Test fun serverErrorIsSwallowed() = runTest(testDispatcher) {
        secrets.set(mediaServerTokenKey("s1"), "tok")
        status = HttpStatusCode.InternalServerError
        val reporter = reporter()

        reporter.started(entry(), 0)
        reporter.progress(entry(), 10_000, paused = false)
        advanceUntilIdle()

        // Both calls were made: the first failure neither threw nor stopped later reports.
        assertEquals(2, requests.size)
    }
}
