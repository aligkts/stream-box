package com.alicious.streambox.dlna

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DlnaDescriptionsTest {

    private val device = DlnaDevice(udn = "1111-2222", baseUrl = "http://192.168.1.20:5000")

    @Test
    fun device_defaultFriendlyNameIsStreamBoxCar() {
        assertEquals("StreamBox (Car)", device.friendlyName)
    }

    @Test
    fun deviceXml_containsUdnFriendlyNameAndThreeServices() {
        val xml = DlnaDescriptions.device(device)
        assertTrue("<UDN>uuid:1111-2222</UDN>" in xml)
        assertTrue("<friendlyName>StreamBox (Car)</friendlyName>" in xml)
        assertTrue("<deviceType>urn:schemas-upnp-org:device:MediaRenderer:1</deviceType>" in xml)
        listOf("avtransport", "rendering", "connection").forEach { name ->
            assertTrue("<SCPDURL>/scpd/$name.xml</SCPDURL>" in xml, name)
            assertTrue("<controlURL>/control/$name</controlURL>" in xml, name)
            assertTrue("<eventSubURL>/event/$name</eventSubURL>" in xml, name)
        }
        assertEquals(3, Regex("<service>").findAll(xml).count())
    }

    @Test
    fun deviceXml_escapesFriendlyName() {
        val xml = DlnaDescriptions.device(device.copy(friendlyName = "A & B <x>"))
        assertTrue("<friendlyName>A &amp; B &lt;x&gt;</friendlyName>" in xml)
        assertFalse("A & B" in xml)
    }

    @Test
    fun service_unknownName_isNull() {
        assertNull(DlnaDescriptions.service("nope"))
    }

    @Test
    fun service_avtransport_listsSetAVTransportURIAndPlay() {
        val xml = assertNotNull(DlnaDescriptions.service("avtransport"))
        assertTrue("<name>SetAVTransportURI</name>" in xml)
        assertTrue("<name>Play</name>" in xml)
        assertTrue("<name>GetTransportInfo</name>" in xml)
    }

    @Test
    fun service_renderingAndConnection_exist() {
        assertTrue("<name>GetVolume</name>" in assertNotNull(DlnaDescriptions.service("rendering")))
        assertTrue("<name>GetProtocolInfo</name>" in assertNotNull(DlnaDescriptions.service("connection")))
    }
}
