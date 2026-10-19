package com.alicious.streambox.data.mediaserver

import com.alicious.streambox.domain.mediaserver.MediaNode
import com.alicious.streambox.domain.mediaserver.MediaNodeKind
import com.alicious.streambox.domain.mediaserver.MediaServerConnection
import com.alicious.streambox.domain.model.MediaServerKind
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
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

    @Test fun connectionToStringHidesSecrets() {
        val text = conn.toString()
        assertFalse(text.contains("tok"))
        assertFalse(text.contains("u1"))
        assertFalse(text.contains("host"))
    }
}
