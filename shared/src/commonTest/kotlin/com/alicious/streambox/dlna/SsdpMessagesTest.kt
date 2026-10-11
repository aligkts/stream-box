package com.alicious.streambox.dlna

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SsdpMessagesTest {

    private val device = DlnaDevice(udn = "1111-2222", baseUrl = "http://192.168.1.20:5000")
    private val renderer = "urn:schemas-upnp-org:device:MediaRenderer:1"

    private fun search(st: String, man: String = "\"ssdp:discover\"") =
        "M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: $man\r\nMX: 2\r\nST: $st\r\n\r\n"

    @Test
    fun parseSearch_acceptsMediaRendererSearch() {
        assertEquals(SsdpSearch(renderer), SsdpMessages.parseSearch(search(renderer)))
    }

    @Test
    fun parseSearch_acceptsSsdpAll() {
        assertEquals(SsdpSearch("ssdp:all"), SsdpMessages.parseSearch(search("ssdp:all")))
    }

    @Test
    fun parseSearch_isCaseInsensitiveOnHeaderNamesAndTrimsValues() {
        val datagram = "M-SEARCH * HTTP/1.1\r\nhost: 239.255.255.250:1900\r\nman :  \"ssdp:discover\" \r\nst :  ssdp:all \r\n\r\n"
        assertEquals(SsdpSearch("ssdp:all"), SsdpMessages.parseSearch(datagram))
    }

    @Test
    fun parseSearch_acceptsBareNewlines() {
        val datagram = "M-SEARCH * HTTP/1.1\nMAN: \"ssdp:discover\"\nST: ssdp:all\n\n"
        assertEquals(SsdpSearch("ssdp:all"), SsdpMessages.parseSearch(datagram))
    }

    @Test
    fun parseSearch_rejectsNotify() {
        assertNull(SsdpMessages.parseSearch("NOTIFY * HTTP/1.1\r\nNT: $renderer\r\nNTS: ssdp:alive\r\n\r\n"))
    }

    @Test
    fun parseSearch_rejectsMissingOrWrongMan() {
        assertNull(SsdpMessages.parseSearch("M-SEARCH * HTTP/1.1\r\nST: ssdp:all\r\n\r\n"))
        assertNull(SsdpMessages.parseSearch(search("ssdp:all", man = "\"ssdp:other\"")))
    }

    @Test
    fun parseSearch_rejectsMissingTarget() {
        assertNull(SsdpMessages.parseSearch("M-SEARCH * HTTP/1.1\r\nMAN: \"ssdp:discover\"\r\n\r\n"))
    }

    @Test
    fun parseSearch_rejectsGarbageAndEmpty() {
        assertNull(SsdpMessages.parseSearch("\u0000\u0001 not ssdp"))
        assertNull(SsdpMessages.parseSearch(""))
    }

    @Test
    fun searchResponses_ssdpAll_returnsOnePerAdvertisedTarget() {
        val responses = SsdpMessages.searchResponses(SsdpSearch("ssdp:all"), device)
        assertEquals(6, responses.size)
        assertEquals(6, responses.map { header(it, "ST") }.toSet().size)
    }

    @Test
    fun searchResponses_specificTarget_returnsExactlyOneWithThatST() {
        val response = SsdpMessages.searchResponses(SsdpSearch(renderer), device).single()
        assertEquals(renderer, header(response, "ST"))
        assertTrue(response.startsWith("HTTP/1.1 200 OK\r\n"))
        assertTrue(response.endsWith("\r\n\r\n"))
    }

    @Test
    fun searchResponses_uuidTarget_matchesOwnUdnOnly() {
        assertEquals(1, SsdpMessages.searchResponses(SsdpSearch("uuid:1111-2222"), device).size)
        assertTrue(SsdpMessages.searchResponses(SsdpSearch("uuid:other"), device).isEmpty())
    }

    @Test
    fun searchResponses_unrelatedTarget_returnsNone() {
        val server = "urn:schemas-upnp-org:device:MediaServer:1"
        assertTrue(SsdpMessages.searchResponses(SsdpSearch(server), device).isEmpty())
    }

    @Test
    fun searchResponse_carriesLocationUsnAndMaxAge1800() {
        val response = SsdpMessages.searchResponses(SsdpSearch(renderer), device).single()
        assertEquals("http://192.168.1.20:5000/device.xml", header(response, "LOCATION"))
        assertEquals("uuid:1111-2222::$renderer", header(response, "USN"))
        assertEquals("max-age=1800", header(response, "CACHE-CONTROL"))
        assertNotNull(header(response, "EXT", allowEmpty = true))
    }

    @Test
    fun notifyAlive_usesNtsAliveAndLocation() {
        val messages = SsdpMessages.notifyAlive(device)
        assertEquals(6, messages.size)
        messages.forEach {
            assertTrue(it.startsWith("NOTIFY * HTTP/1.1\r\n"))
            assertEquals("ssdp:alive", header(it, "NTS"))
            assertEquals("http://192.168.1.20:5000/device.xml", header(it, "LOCATION"))
            assertEquals("239.255.255.250:1900", header(it, "HOST"))
        }
    }

    @Test
    fun notifyByeBye_usesNtsByebye() {
        val messages = SsdpMessages.notifyByeBye(device)
        assertEquals(6, messages.size)
        messages.forEach { assertEquals("ssdp:byebye", header(it, "NTS")) }
    }

    private fun header(message: String, name: String, allowEmpty: Boolean = false): String? =
        message.split("\r\n")
            .firstOrNull { it.substringBefore(":").equals(name, ignoreCase = true) && ":" in it }
            ?.substringAfter(":")?.trim()
            ?.takeIf { allowEmpty || it.isNotEmpty() }
}
