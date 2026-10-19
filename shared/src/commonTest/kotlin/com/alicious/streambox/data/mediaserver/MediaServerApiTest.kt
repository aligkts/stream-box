package com.alicious.streambox.data.mediaserver

import com.alicious.streambox.domain.mediaserver.MediaNode
import com.alicious.streambox.domain.mediaserver.MediaNodeKind
import com.alicious.streambox.domain.mediaserver.MediaServerConnection
import com.alicious.streambox.domain.model.MediaServerKind
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MediaServerApiTest {
    private val requests = mutableListOf<HttpRequestData>()

    private fun api(
        status: HttpStatusCode = HttpStatusCode.OK,
        body: (HttpRequestData) -> String = { "{}" },
    ): MediaServerApi {
        val engine = MockEngine { request ->
            requests += request
            respondJson(body(request), status)
        }
        return MediaServerApi(HttpClient(engine) { expectSuccess = false }, appVersion = "1.0", deviceName = "Pixel")
    }

    private fun MockRequestHandleScope.respondJson(text: String, status: HttpStatusCode): HttpResponseData =
        respond(text, status, headersOf(HttpHeaders.ContentType, "application/json"))

    private val conn = MediaServerConnection(
        kind = MediaServerKind.JELLYFIN,
        baseUrl = "http://host:8096",
        userId = "u1",
        token = "tok",
        deviceId = "dev1",
    )

    private fun node(id: String, kind: MediaNodeKind) = MediaNode(
        id = id, name = id, kind = kind, playable = false, positionMillis = 0, durationMillis = 0,
        seasonNumber = null, episodeNumber = null, seriesName = null,
    )

    @Test fun publicInfoDetectsJellyfinAndEmby() = runTest {
        val jf = api { """{"ProductName":"Jellyfin Server","ServerName":"Home","Id":"x"}""" }
            .publicInfo("http://host:8096")
        assertEquals(MediaServerInfo(MediaServerKind.JELLYFIN, "Home"), jf)
        assertTrue(requests.last().url.encodedPath.endsWith("/System/Info/Public"))

        val emby = api { """{"ProductName":"Emby Server","ServerName":"Den"}""" }.publicInfo("http://host:8096")
        assertEquals(MediaServerKind.EMBY, emby.kind)

        assertFailsWith<NotAMediaServerException> {
            api { """{"ProductName":"Plex","ServerName":"P"}""" }.publicInfo("http://host:8096")
        }
    }

    @Test fun authenticatePostsCredentialsInBodyOnly() = runTest {
        val auth = api { """{"User":{"Id":"u1","Name":"demo"},"AccessToken":"tok"}""" }
            .authenticate("http://host:8096", MediaServerKind.JELLYFIN, "dev1", "demo", "s3cret")
        assertEquals(MediaServerAuth("u1", "demo", "tok"), auth)
        assertFalse(auth.toString().contains("tok"))

        val req = requests.single()
        assertEquals(HttpMethod.Post, req.method)
        assertTrue(req.url.encodedPath.endsWith("/Users/AuthenticateByName"))
        val url = req.url.toString()
        assertFalse(url.contains("demo"))
        assertFalse(url.contains("s3cret"))
        val bodyText = (req.body as OutgoingContent.ByteArrayContent).bytes().decodeToString()
        val json = Json.parseToJsonElement(bodyText).jsonObject
        assertEquals("demo", json["Username"]?.jsonPrimitive?.content)
        assertEquals("s3cret", json["Pw"]?.jsonPrimitive?.content)
        for (name in listOf(HttpHeaders.Authorization, "X-Emby-Authorization")) {
            val value = req.headers[name] ?: error("missing $name")
            assertTrue(value.startsWith("MediaBrowser "), value)
            assertTrue(value.contains("Client=\"StreamBox\""), value)
            assertTrue(value.contains("DeviceId=\"dev1\""), value)
            assertFalse(value.contains("Token="), value)
        }
    }

    @Test fun signedInRequestsCarryToken() = runTest {
        api { """{"Items":[],"TotalRecordCount":0}""" }.libraries(conn)
        val req = requests.single()
        assertTrue(req.url.encodedPath.endsWith("/Users/u1/Views"))
        assertTrue(req.headers[HttpHeaders.Authorization]!!.endsWith("Token=\"tok\""))
        assertTrue(req.headers["X-Emby-Authorization"]!!.endsWith("Token=\"tok\""))
        assertEquals("tok", req.headers["X-Emby-Token"])
    }

    @Test fun childrenOfSeasonSortsByEpisode() = runTest {
        val page = api { """{"Items":[],"TotalRecordCount":250}""" }
            .children(conn, node("s1", MediaNodeKind.SEASON), startIndex = 100)
        assertEquals(250, page.total)
        val url = requests.single().url
        assertTrue(url.encodedPath.endsWith("/Users/u1/Items"))
        assertEquals("ParentIndexNumber,IndexNumber,SortName", url.parameters["SortBy"])
        assertEquals("s1", url.parameters["ParentId"])
        assertEquals("100", url.parameters["StartIndex"])
        assertEquals("100", url.parameters["Limit"])
        assertEquals("UserData,RunTimeTicks", url.parameters["Fields"])
        assertEquals("false", url.parameters["EnableImages"])

        api { """{"Items":[],"TotalRecordCount":0}""" }.children(conn, node("lib", MediaNodeKind.LIBRARY), 0)
        assertEquals("SortName", requests.last().url.parameters["SortBy"])
    }

    @Test fun ticksBecomeMillis() = runTest {
        val items = api {
            """{"Items":[{"Id":"e1","Name":"Pilot","Type":"Episode","RunTimeTicks":72000000000,
               "ParentIndexNumber":1,"IndexNumber":3,"SeriesName":"Show",
               "UserData":{"PlaybackPositionTicks":600000000}}],"TotalRecordCount":1}"""
        }.continueWatching(conn)
        val e = items.single()
        assertEquals(7_200_000L, e.durationMillis)
        assertEquals(60_000L, e.positionMillis)
        assertEquals(MediaNodeKind.EPISODE, e.kind)
        assertTrue(e.playable)
        assertEquals(1, e.seasonNumber)
        assertEquals(3, e.episodeNumber)
        assertEquals("Show", e.seriesName)
        assertTrue(requests.single().url.encodedPath.endsWith("/Users/u1/Items/Resume"))
    }

    @Test fun unknownTypesDropped() = runTest {
        val page = api {
            """{"Items":[
                {"Id":"a","Name":"Song","Type":"Audio"},
                {"Id":"b","Name":"Film","Type":"Movie"},
                {"Id":"c","Name":"Album","Type":"MusicAlbum"},
                {"Id":"d","Name":"Clip","Type":"MusicVideo"},
                {"Id":"e","Name":"Box","Type":"BoxSet"},
                {"Id":"f","Name":"Show","Type":"Series"},
                {"Id":"g","Name":"Nothing"}
            ],"TotalRecordCount":7}"""
        }.children(conn, node("lib", MediaNodeKind.LIBRARY), 0)
        assertEquals(listOf("b", "d", "e", "f"), page.items.map { it.id })
        assertEquals(
            listOf(MediaNodeKind.MOVIE, MediaNodeKind.VIDEO, MediaNodeKind.FOLDER, MediaNodeKind.SERIES),
            page.items.map { it.kind },
        )
        assertEquals(listOf(true, true, false, false), page.items.map { it.playable })
    }

    @Test fun http401Throws() = runTest {
        val e = assertFailsWith<MediaServerHttpException> {
            api(status = HttpStatusCode.Unauthorized) { "" }.libraries(conn)
        }
        assertEquals(401, e.code)
        assertEquals("Media server HTTP 401", e.message)
    }

    @Test fun progressReportsPostTicks() = runTest {
        val a = api { "" }
        a.reportStart(conn, "e1", 1_000, "ps1")
        a.reportProgress(conn, "e1", 2_000, paused = true, playSessionId = "ps1")
        a.reportStopped(conn, "e1", 3_000, "ps1")
        a.logout(conn)
        assertEquals(
            listOf("/Sessions/Playing", "/Sessions/Playing/Progress", "/Sessions/Playing/Stopped", "/Sessions/Logout"),
            requests.map { it.url.encodedPath },
        )
        assertTrue(requests.all { it.method == HttpMethod.Post })
        val progress = Json.parseToJsonElement(
            (requests[1].body as OutgoingContent.ByteArrayContent).bytes().decodeToString(),
        ).jsonObject
        assertEquals("e1", progress["ItemId"]?.jsonPrimitive?.content)
        assertEquals("20000000", progress["PositionTicks"]?.jsonPrimitive?.content)
        assertEquals("true", progress["IsPaused"]?.jsonPrimitive?.content)
        assertEquals("ps1", progress["PlaySessionId"]?.jsonPrimitive?.content)
    }

    private fun throwingApi(error: Throwable) = MediaServerApi(
        HttpClient(MockEngine { request -> requests += request; throw error }) { expectSuccess = false },
        appVersion = "1.0",
        deviceName = "Pixel",
    )

    private fun assertSanitized(e: Throwable, vararg secrets: String) {
        assertNull(e.cause)
        for (text in listOf(e.message.orEmpty(), e.toString())) {
            for (secret in secrets) assertFalse(text.contains(secret), "leaked '$secret' in: $text")
        }
    }

    @Test fun transportErrorsAreSanitized() = runTest {
        val raw = IOException("Failed to connect to http://secret-host:8096/Users/user-42/Views")
        val e = assertFailsWith<MediaServerUnreachableException> {
            throwingApi(raw).libraries(conn.copy(baseUrl = "http://secret-host:8096", userId = "user-42"))
        }
        assertSanitized(e, "secret-host", "user-42", "tok")
        assertEquals(MediaServerError.UNREACHABLE, mediaServerErrorText(e))

        val timeout = assertFailsWith<MediaServerUnreachableException> {
            throwingApi(HttpRequestTimeoutException("http://secret-host:8096/Users/user-42/Items", 1_000))
                .publicInfo("http://secret-host:8096")
        }
        assertSanitized(timeout, "secret-host", "user-42")
    }

    @Test fun malformedAuthBodyIsSanitized() = runTest {
        val e = assertFailsWith<MediaServerProtocolException> {
            api { """{"User":{"Id":"user-42","Name":"demo"},"AccessToken":"tok-secret-123",""" }
                .authenticate("http://secret-host:8096", MediaServerKind.JELLYFIN, "dev1", "demo", "pw")
        }
        assertSanitized(e, "tok-secret-123", "user-42", "secret-host")
        assertEquals(MediaServerError.FAILED, mediaServerErrorText(e, duringSignIn = true))
    }

    @Test fun authReplyWithoutTokenIsProtocolError() = runTest {
        val e = assertFailsWith<MediaServerProtocolException> {
            api { """{"User":{"Id":"u1","Name":"demo"}}""" }
                .authenticate("http://host:8096", MediaServerKind.EMBY, "dev1", "demo", "pw")
        }
        assertEquals(MediaServerError.FAILED, mediaServerErrorText(e, duringSignIn = true))
    }

    @Test fun publicInfoServerErrorIsHttpNotNotAServer() = runTest {
        val e = assertFailsWith<MediaServerHttpException> {
            api(status = HttpStatusCode.ServiceUnavailable) { "" }.publicInfo("http://host:8096")
        }
        assertEquals(503, e.code)
        assertEquals(MediaServerError.FAILED, mediaServerErrorText(e))
        assertFailsWith<NotAMediaServerException> {
            api(status = HttpStatusCode.NotFound) { "" }.publicInfo("http://host:8096")
        }
        assertFailsWith<NotAMediaServerException> {
            api { "<html>not json</html>" }.publicInfo("http://host:8096")
        }
    }

    @Test fun authHeaderValuesAreUrlEncodedAscii() = runTest {
        val engine = MockEngine { request -> requests += request; respondJson("""{"Items":[]}""", HttpStatusCode.OK) }
        MediaServerApi(HttpClient(engine) { expectSuccess = false }, appVersion = "1.2 beta", deviceName = "Ali'nin iPhone'u, ı")
            .libraries(conn)
        val value = requests.single().headers[HttpHeaders.Authorization]!!
        assertTrue(value.all { it.code in 0x20..0x7E }, value)
        assertFalse(value.contains("ı"))
        assertTrue(value.contains("Device=\"Ali%27nin%20iPhone%27u%2C%20%C4%B1\""), value)
        assertTrue(value.contains("Version=\"1.2%20beta\""), value)
        assertTrue(value.contains("DeviceId=\"dev1\""), value)
        assertTrue(value.endsWith("Token=\"tok\""), value)
        // Only the four separators between the five parts are raw commas.
        assertEquals(4, value.count { it == ',' })
    }

    @Test fun connectionToStringHidesSecrets() {
        val text = conn.toString()
        assertFalse(text.contains("tok"))
        assertFalse(text.contains("u1"))
        assertFalse(text.contains("host"))
    }
}
