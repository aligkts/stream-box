package com.alicious.streambox.dlna

data class SsdpSearch(val target: String)

/** SSDP (UPnP discovery) text messages. Pure functions; the sockets live on the platform side. */
object SsdpMessages {
    const val GROUP = "239.255.255.250"
    const val PORT = 1900
    private const val MAX_AGE = 1800
    private const val SERVER = "iOS/1.0 UPnP/1.0 StreamBox/1.0"

    fun parseSearch(datagram: String): SsdpSearch? {
        val lines = datagram.split("\r\n", "\n")
        if (!lines.first().trim().startsWith("M-SEARCH ", ignoreCase = true)) return null
        val headers = lines.drop(1)
            .filter { ":" in it }
            .associate { it.substringBefore(":").trim().lowercase() to it.substringAfter(":").trim() }
        if (headers["man"]?.trim('"')?.equals("ssdp:discover", ignoreCase = true) != true) return null
        val target = headers["st"]?.takeIf { it.isNotEmpty() } ?: return null
        return SsdpSearch(target)
    }

    fun searchResponses(search: SsdpSearch, device: DlnaDevice): List<String> =
        advertised(device)
            .filter { search.target == "ssdp:all" || search.target == it.first }
            .map { (target, usn) ->
                message(
                    "HTTP/1.1 200 OK",
                    "CACHE-CONTROL" to "max-age=$MAX_AGE",
                    "EXT" to "",
                    "LOCATION" to device.location,
                    "SERVER" to SERVER,
                    "ST" to target,
                    "USN" to usn,
                )
            }

    fun notifyAlive(device: DlnaDevice): List<String> =
        advertised(device).map { (target, usn) ->
            message(
                "NOTIFY * HTTP/1.1",
                "HOST" to "$GROUP:$PORT",
                "CACHE-CONTROL" to "max-age=$MAX_AGE",
                "LOCATION" to device.location,
                "NT" to target,
                "NTS" to "ssdp:alive",
                "SERVER" to SERVER,
                "USN" to usn,
            )
        }

    fun notifyByeBye(device: DlnaDevice): List<String> =
        advertised(device).map { (target, usn) ->
            message(
                "NOTIFY * HTTP/1.1",
                "HOST" to "$GROUP:$PORT",
                "NT" to target,
                "NTS" to "ssdp:byebye",
                "USN" to usn,
            )
        }

    /** (search target, USN) for everything this device answers for. */
    private fun advertised(device: DlnaDevice): List<Pair<String, String>> = buildList {
        add("upnp:rootdevice" to "${device.uuid}::upnp:rootdevice")
        add(device.uuid to device.uuid)
        add(DlnaServices.DEVICE_TYPE to "${device.uuid}::${DlnaServices.DEVICE_TYPE}")
        DlnaServices.ALL.forEach { add(it.type to "${device.uuid}::${it.type}") }
    }

    private fun message(startLine: String, vararg headers: Pair<String, String>): String =
        buildString {
            append(startLine).append("\r\n")
            headers.forEach { (name, value) -> append(name).append(": ").append(value).append("\r\n") }
            append("\r\n")
        }
}
