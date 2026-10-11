package com.alicious.streambox.dlna

/** UPnP device and service description documents. */
object DlnaDescriptions {

    fun device(device: DlnaDevice): String = buildString {
        append("""<?xml version="1.0" encoding="utf-8"?>""").append('\n')
        append("""<root xmlns="urn:schemas-upnp-org:device-1-0" xmlns:dlna="urn:schemas-dlna-org:device-1-0">""")
        append("<specVersion><major>1</major><minor>0</minor></specVersion>")
        append("<device>")
        append("<deviceType>${DlnaServices.DEVICE_TYPE}</deviceType>")
        append("<friendlyName>${Soap.escape(device.friendlyName)}</friendlyName>")
        append("<manufacturer>StreamBox</manufacturer>")
        append("<modelName>StreamBox</modelName>")
        append("<modelNumber>1</modelNumber>")
        append("<UDN>${device.uuid}</UDN>")
        append("<dlna:X_DLNADOC>DMR-1.50</dlna:X_DLNADOC>")
        append("<serviceList>")
        DlnaServices.ALL.forEach { service ->
            append("<service>")
            append("<serviceType>${service.type}</serviceType>")
            append("<serviceId>${service.id}</serviceId>")
            append("<SCPDURL>/scpd/${service.name}.xml</SCPDURL>")
            append("<controlURL>/control/${service.name}</controlURL>")
            append("<eventSubURL>/event/${service.name}</eventSubURL>")
            append("</service>")
        }
        append("</serviceList>")
        append("</device>")
        append("</root>")
    }

    fun service(name: String): String? = actions[name]?.let(::scpd)

    private class Action(val name: String, val inputs: List<String> = emptyList(), val outputs: List<String> = emptyList())

    private val actions: Map<String, List<Action>> = mapOf(
        "avtransport" to listOf(
            Action("SetAVTransportURI", listOf("InstanceID", "CurrentURI", "CurrentURIMetaData")),
            Action("Play", listOf("InstanceID", "Speed")),
            Action("Pause", listOf("InstanceID")),
            Action("Stop", listOf("InstanceID")),
            Action("Seek", listOf("InstanceID", "Unit", "Target")),
            Action("GetTransportInfo", listOf("InstanceID"), listOf("CurrentTransportState", "CurrentTransportStatus", "CurrentSpeed")),
            Action("GetPositionInfo", listOf("InstanceID"), listOf("Track", "TrackDuration", "TrackMetaData", "TrackURI", "RelTime", "AbsTime", "RelCount", "AbsCount")),
            Action("GetMediaInfo", listOf("InstanceID"), listOf("NrTracks", "MediaDuration", "CurrentURI", "CurrentURIMetaData", "NextURI", "NextURIMetaData", "PlayMedium", "RecordMedium", "WriteStatus")),
            Action("GetDeviceCapabilities", listOf("InstanceID"), listOf("PlayMedia", "RecMedia", "RecQualityModes")),
            Action("GetTransportSettings", listOf("InstanceID"), listOf("PlayMode", "RecQualityMode")),
            Action("GetCurrentTransportActions", listOf("InstanceID"), listOf("Actions")),
        ),
        "rendering" to listOf(
            Action("GetVolume", listOf("InstanceID", "Channel"), listOf("CurrentVolume")),
            Action("SetVolume", listOf("InstanceID", "Channel", "DesiredVolume")),
            Action("GetMute", listOf("InstanceID", "Channel"), listOf("CurrentMute")),
            Action("SetMute", listOf("InstanceID", "Channel", "DesiredMute")),
        ),
        "connection" to listOf(
            Action("GetProtocolInfo", outputs = listOf("Source", "Sink")),
            Action("GetCurrentConnectionIDs", outputs = listOf("ConnectionIDs")),
            Action("GetCurrentConnectionInfo", listOf("ConnectionID"), listOf("RcsID", "AVTransportID", "ProtocolInfo", "PeerConnectionManager", "PeerConnectionID", "Direction", "Status")),
        ),
    )

    private fun scpd(actions: List<Action>): String = buildString {
        append("""<?xml version="1.0" encoding="utf-8"?>""").append('\n')
        append("""<scpd xmlns="urn:schemas-upnp-org:service-1-0">""")
        append("<specVersion><major>1</major><minor>0</minor></specVersion>")
        append("<actionList>")
        actions.forEach { action ->
            append("<action><name>${action.name}</name><argumentList>")
            action.inputs.forEach { append(argument(it, "in")) }
            action.outputs.forEach { append(argument(it, "out")) }
            append("</argumentList></action>")
        }
        append("</actionList>")
        append("<serviceStateTable>")
        actions.flatMap { it.inputs + it.outputs }.distinct().forEach { name ->
            append("""<stateVariable sendEvents="no"><name>A_ARG_TYPE_$name</name><dataType>string</dataType></stateVariable>""")
        }
        append("</serviceStateTable>")
        append("</scpd>")
    }

    private fun argument(name: String, direction: String) =
        "<argument><name>$name</name><direction>$direction</direction>" +
            "<relatedStateVariable>A_ARG_TYPE_$name</relatedStateVariable></argument>"
}
