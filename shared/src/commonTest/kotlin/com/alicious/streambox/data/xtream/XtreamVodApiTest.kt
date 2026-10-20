package com.alicious.streambox.data.xtream

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class XtreamVodApiTest {
    private val requests = mutableListOf<HttpRequestData>()
    private val account = XtreamAccount("http://secret-host:8080", "alice-user", "hunter2-pass")

    private fun api(status: HttpStatusCode = HttpStatusCode.OK, body: String = "[]"): XtreamVodApi {
        val engine = MockEngine { request ->
            requests += request
            respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))
        }
        return XtreamVodApi(HttpClient(engine) { expectSuccess = false })
    }

    private fun throwingApi(e: Throwable) =
        XtreamVodApi(HttpClient(MockEngine { throw e }) { expectSuccess = false })

    @Test fun requestsUseActionsAndCategory() = runTest {
        val a = api()
        a.vodCategories(account)
        a.vodStreams(account, "7")
        a.seriesCategories(account)
        a.series(account, "9")
        api(body = "{}").also { it.seriesInfo(account, "42") }
        val urls = requests.map { it.url.toString() }
        assertTrue(urls[0].contains("action=get_vod_categories"))
        assertTrue(urls[1].contains("action=get_vod_streams") && urls[1].contains("category_id=7"))
        assertTrue(urls[2].contains("action=get_series_categories"))
        assertTrue(urls[3].contains("action=get_series") && urls[3].contains("category_id=9"))
        assertTrue(urls[4].contains("action=get_series_info") && urls[4].contains("series_id=42"))
        assertTrue(urls[0].contains("username=alice-user"))
    }

    @Test fun parsesCategoriesAndStreams() = runTest {
        val cats = api(body = """[{"category_id":"3","category_name":"Action"},{"category_id":4,"category_name":"Drama"}]""")
            .vodCategories(account)
        assertEquals(listOf(XtreamCategory("3", "Action"), XtreamCategory("4", "Drama")), cats)
    }

    @Test fun http401Throws() = runTest {
        val e = assertFailsWith<XtreamVodHttpException> { api(HttpStatusCode.Unauthorized).vodCategories(account) }
        assertEquals(401, e.code)
    }

    @Test fun errorsAreSanitized() = runTest {
        val io = assertFailsWith<XtreamVodUnreachableException> {
            throwingApi(IOException("connect failed secret-host alice-user hunter2-pass")).vodCategories(account)
        }
        assertClean(io)
        val bad = assertFailsWith<XtreamVodProtocolException> {
            api(body = "<html>secret-host hunter2-pass").vodCategories(account)
        }
        assertClean(bad)
        val bad2 = assertFailsWith<XtreamVodProtocolException> {
            api(body = "{not json hunter2-pass").seriesInfo(account, "1")
        }
        assertClean(bad2)
    }

    @Test fun accountToStringIsRedacted() {
        assertEquals("XtreamAccount(<redacted>)", account.toString())
    }

    private fun assertClean(e: Throwable) {
        assertNull(e.cause)
        for (text in listOf(e.message.orEmpty(), e.toString())) {
            for (secret in listOf("secret-host", "alice-user", "hunter2-pass")) {
                assertFalse(text.contains(secret), "leaked $secret")
            }
        }
    }

    @Test fun authZeroThrowsAuthException() = runTest {
        val body = """{"user_info":{"auth":0}}"""
        val e = assertFailsWith<XtreamVodAuthException> { api(body = body).vodStreams(account, "1") }
        assertClean(e)
        assertFailsWith<XtreamVodAuthException> { api(body = """{"user_info":{"auth":"0"}}""").seriesInfo(account, "1") }
    }

    @Test fun otherExceptionsAreSanitized() = runTest {
        val e = assertFailsWith<XtreamVodUnreachableException> {
            throwingApi(IllegalStateException("boom secret-host hunter2-pass")).vodCategories(account)
        }
        assertClean(e)
    }

    @Test fun falseAndEmptyObjectReadAsEmpty() = runTest {
        for (body in listOf("false", "{}")) {
            assertEquals(emptyList(), api(body = body).vodCategories(account))
            assertEquals(emptyList(), api(body = body).vodStreams(account, "1"))
            assertEquals(emptyList(), api(body = body).seriesCategories(account))
            assertEquals(emptyList(), api(body = body).series(account, "1"))
        }
    }
}
