package com.alicious.streambox.dlna

/**
 * Identity of this receiver on the local network.
 * [udn] is the bare UUID (no "uuid:" prefix); [baseUrl] is "http://<ip>:<port>" with no trailing slash.
 */
data class DlnaDevice(
    val udn: String,
    val baseUrl: String,
    val friendlyName: String = "StreamBox (Car)",
) {
    val location: String get() = "$baseUrl/device.xml"
    val uuid: String get() = "uuid:$udn"
}

internal data class DlnaService(val name: String, val type: String, val id: String)

internal object DlnaServices {
    const val DEVICE_TYPE = "urn:schemas-upnp-org:device:MediaRenderer:1"
    val AV_TRANSPORT = DlnaService(
        "avtransport", "urn:schemas-upnp-org:service:AVTransport:1", "urn:upnp-org:serviceId:AVTransport",
    )
    val RENDERING = DlnaService(
        "rendering", "urn:schemas-upnp-org:service:RenderingControl:1", "urn:upnp-org:serviceId:RenderingControl",
    )
    val CONNECTION = DlnaService(
        "connection", "urn:schemas-upnp-org:service:ConnectionManager:1", "urn:upnp-org:serviceId:ConnectionManager",
    )
    val ALL = listOf(AV_TRANSPORT, RENDERING, CONNECTION)

    fun byName(name: String): DlnaService? = ALL.firstOrNull { it.name == name }
    fun byType(type: String): DlnaService? = ALL.firstOrNull { it.type == type }
}
