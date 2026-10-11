package com.alicious.streambox.dlna

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SoapTest {

    private val avTransport = "urn:schemas-upnp-org:service:AVTransport:1"

    private fun envelope(action: String, inner: String, type: String = avTransport) =
        """<?xml version="1.0"?><s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" """ +
            """s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/"><s:Body>""" +
            """<u:$action xmlns:u="$type">$inner</u:$action></s:Body></s:Envelope>"""

    @Test
    fun parse_readsServiceActionAndArguments() {
        val body = envelope(
            "SetAVTransportURI",
            "<InstanceID>0</InstanceID><CurrentURI>http://h/a.m3u8</CurrentURI><CurrentURIMetaData></CurrentURIMetaData>",
        )
        val request = assertNotNull(Soap.parse("\"$avTransport#SetAVTransportURI\"", body))
        assertEquals("avtransport", request.service)
        assertEquals("SetAVTransportURI", request.action)
        assertEquals("0", request.args["InstanceID"])
        assertEquals("http://h/a.m3u8", request.args["CurrentURI"])
        assertEquals("", request.args["CurrentURIMetaData"])
    }

    @Test
    fun parse_unescapesArgumentValuesOnce() {
        val body = envelope("SetAVTransportURI", "<CurrentURI>http://h/a?x=1&amp;y=2&amp;amp;z</CurrentURI>")
        val request = assertNotNull(Soap.parse("$avTransport#SetAVTransportURI", body))
        assertEquals("http://h/a?x=1&y=2&amp;z", request.args["CurrentURI"])
    }

    @Test
    fun parse_acceptsQuotedAndUnquotedSoapActionHeader() {
        val body = envelope("Play", "<InstanceID>0</InstanceID><Speed>1</Speed>")
        assertEquals("Play", Soap.parse("\"$avTransport#Play\"", body)?.action)
        assertEquals("Play", Soap.parse("$avTransport#Play", body)?.action)
    }

    @Test
    fun parse_selfClosingArgument_isEmptyString() {
        val body = envelope("SetAVTransportURI", "<CurrentURI>http://h/a</CurrentURI><CurrentURIMetaData/>")
        assertEquals("", Soap.parse("$avTransport#SetAVTransportURI", body)?.args?.get("CurrentURIMetaData"))
    }

    @Test
    fun parse_otherServices() {
        val rendering = "urn:schemas-upnp-org:service:RenderingControl:1"
        val body = envelope("GetVolume", "<InstanceID>0</InstanceID><Channel>Master</Channel>", rendering)
        assertEquals("rendering", Soap.parse("$rendering#GetVolume", body)?.service)
    }

    @Test
    fun parse_missingHeaderOrMalformedBody_isNull() {
        val body = envelope("Play", "")
        assertNull(Soap.parse(null, body))
        assertNull(Soap.parse("no-hash-here", body))
        assertNull(Soap.parse("urn:unknown:service:X:1#Play", body))
        assertNull(Soap.parse("$avTransport#Play", "<<<not xml"))
        assertNull(Soap.parse("$avTransport#Play", ""))
    }

    @Test
    fun fault_containsUpnpErrorCodeAndStatus500() {
        val fault = Soap.fault(714, "Illegal MIME-type")
        assertEquals(500, fault.httpStatus)
        assertTrue("<errorCode>714</errorCode>" in fault.body)
        assertTrue("<errorDescription>Illegal MIME-type</errorDescription>" in fault.body)
        assertTrue("UPnPError" in fault.body)
    }

    @Test
    fun response_escapesValuesAndNamesTheAction() {
        val result = Soap.response("avtransport", "GetMediaInfo", mapOf("CurrentURI" to "http://h/a?x=1&y=2"))
        assertEquals(200, result.httpStatus)
        assertTrue("<u:GetMediaInfoResponse xmlns:u=\"$avTransport\">" in result.body)
        assertTrue("<CurrentURI>http://h/a?x=1&amp;y=2</CurrentURI>" in result.body)
    }
}
