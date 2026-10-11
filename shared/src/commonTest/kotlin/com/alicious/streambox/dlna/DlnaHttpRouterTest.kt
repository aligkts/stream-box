package com.alicious.streambox.dlna

import com.alicious.streambox.fakes.FakePlaylistRepository
import com.alicious.streambox.fakes.FakeSettingsRepository
import com.alicious.streambox.fakes.FakeStreamPlayer
import com.alicious.streambox.fakes.RecordingAnalytics
import com.alicious.streambox.player.PlaybackSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class DlnaHttpRouterTest {

    private val avTransport = "urn:schemas-upnp-org:service:AVTransport:1"
    private val device = DlnaDevice(udn = "1111-2222", baseUrl = "http://192.168.1.20:5000")

    private fun TestScope.router(): DlnaHttpRouter {
        val scope = CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler))
        val settings = FakeSettingsRepository()
        val analytics = RecordingAnalytics()
        val session = PlaybackSession({ FakeStreamPlayer() }, FakePlaylistRepository(), settings, analytics, scope)
        val renderer = DlnaRenderer(session, CastQuota(settings) { false }, analytics, scope)
        return DlnaHttpRouter(renderer) { device }
    }

    private fun request(method: String, path: String, headers: Map<String, String> = emptyMap(), body: String = "") =
        DlnaHttpRequest(method, path, headers, body)

    private fun soap(action: String) =
        """<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"><s:Body>""" +
            """<u:$action xmlns:u="$avTransport"><InstanceID>0</InstanceID></u:$action></s:Body></s:Envelope>"""

    @Test
    fun getDeviceXml_returns200Xml() = runTest {
        val response = router().handle(request("GET", "/device.xml"))
        assertEquals(200, response.status)
        assertTrue("<UDN>uuid:1111-2222</UDN>" in response.body)
        assertEquals("text/xml; charset=\"utf-8\"", response.headers["Content-Type"])
    }

    @Test
    fun getDeviceXml_ignoresQueryString() = runTest {
        assertEquals(200, router().handle(request("GET", "/device.xml?x=1")).status)
    }

    @Test
    fun getScpd_knownAndUnknown() = runTest {
        val router = router()
        assertEquals(200, router.handle(request("GET", "/scpd/avtransport.xml")).status)
        assertEquals(200, router.handle(request("GET", "/scpd/rendering.xml")).status)
        assertEquals(404, router.handle(request("GET", "/scpd/nope.xml")).status)
    }

    @Test
    fun postControl_dispatchesToRenderer() = runTest {
        val response = router().handle(
            request("POST", "/control/avtransport", mapOf("SOAPACTION" to "\"$avTransport#GetTransportInfo\""), soap("GetTransportInfo")),
        )
        assertEquals(200, response.status)
        assertTrue("<CurrentTransportState>NO_MEDIA_PRESENT</CurrentTransportState>" in response.body)
        assertEquals("text/xml; charset=\"utf-8\"", response.headers["Content-Type"])
    }

    @Test
    fun postControl_headerNameCaseInsensitive() = runTest {
        val response = router().handle(
            request("POST", "/control/avtransport", mapOf("soapaction" to "$avTransport#GetTransportInfo"), soap("GetTransportInfo")),
        )
        assertEquals(200, response.status)
    }

    @Test
    fun postControl_malformedSoap_returnsFault402() = runTest {
        val router = router()
        val noHeader = router.handle(request("POST", "/control/avtransport", body = soap("Play")))
        assertEquals(500, noHeader.status)
        assertTrue("<errorCode>402</errorCode>" in noHeader.body)
        val badBody = router.handle(
            request("POST", "/control/avtransport", mapOf("SOAPACTION" to "$avTransport#Play"), "garbage"),
        )
        assertTrue("<errorCode>402</errorCode>" in badBody.body)
    }

    @Test
    fun postControl_upnpFaultUsesStatus500() = runTest {
        val response = router().handle(
            request("POST", "/control/avtransport", mapOf("SOAPACTION" to "$avTransport#Play"), soap("Play")),
        )
        assertEquals(500, response.status)
        assertTrue("<errorCode>701</errorCode>" in response.body)
    }

    @Test
    fun postControl_unknownService_returns404() = runTest {
        assertEquals(404, router().handle(request("POST", "/control/nope", body = soap("Play"))).status)
    }

    @Test
    fun getOnControlPath_returns405() = runTest {
        assertEquals(405, router().handle(request("GET", "/control/avtransport")).status)
    }

    @Test
    fun subscribe_returnsSidAndTimeout() = runTest {
        val router = router()
        val first = router.handle(request("SUBSCRIBE", "/event/avtransport", mapOf("CALLBACK" to "<http://10.0.0.5:1/cb>", "NT" to "upnp:event")))
        val second = router.handle(request("SUBSCRIBE", "/event/rendering"))
        assertEquals(200, first.status)
        assertTrue(first.headers.getValue("SID").startsWith("uuid:"))
        assertEquals("Second-1800", first.headers["TIMEOUT"])
        assertNotEquals(first.headers["SID"], second.headers["SID"])
    }

    @Test
    fun unsubscribe_returns200() = runTest {
        assertEquals(200, router().handle(request("UNSUBSCRIBE", "/event/avtransport", mapOf("SID" to "uuid:x"))).status)
    }

    @Test
    fun unknownPathOrMethod_returns404() = runTest {
        val router = router()
        assertEquals(404, router.handle(request("GET", "/")).status)
        assertEquals(404, router.handle(request("GET", "/../etc/passwd")).status)
        assertEquals(404, router.handle(request("DELETE", "/device.xml")).status)
    }
}
