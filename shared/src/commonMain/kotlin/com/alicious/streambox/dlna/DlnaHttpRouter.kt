package com.alicious.streambox.dlna

import com.alicious.streambox.util.randomId

data class DlnaHttpRequest(
    val method: String,
    val path: String,
    val headers: Map<String, String>,
    val body: String,
)

data class DlnaHttpResponse(
    val status: Int,
    val headers: Map<String, String> = emptyMap(),
    val body: String = "",
)

/** Routes the receiver's HTTP endpoints: descriptions, SOAP control, and event subscriptions. */
class DlnaHttpRouter(
    private val renderer: DlnaRenderer,
    private val device: () -> DlnaDevice,
) {
    suspend fun handle(request: DlnaHttpRequest): DlnaHttpResponse {
        val method = request.method.uppercase()
        val path = request.path.substringBefore('?')
        return when {
            path == "/device.xml" && method == "GET" -> xml(200, DlnaDescriptions.device(device()))
            path.startsWith("/scpd/") && method == "GET" ->
                DlnaDescriptions.service(path.removePrefix("/scpd/").removeSuffix(".xml"))
                    ?.takeIf { path.endsWith(".xml") }
                    ?.let { xml(200, it) }
                    ?: notFound()
            path.startsWith("/control/") -> control(method, path.removePrefix("/control/"), request)
            path.startsWith("/event/") -> event(method, path.removePrefix("/event/"))
            else -> notFound()
        }
    }

    private suspend fun control(method: String, service: String, request: DlnaHttpRequest): DlnaHttpResponse {
        if (DlnaServices.byName(service) == null) return notFound()
        if (method != "POST") return DlnaHttpResponse(405, mapOf("Allow" to "POST"))
        val soapAction = request.headers.entries
            .firstOrNull { it.key.trim().equals("SOAPACTION", ignoreCase = true) }?.value
        val soap = Soap.parse(soapAction, request.body)?.takeIf { it.service == service }
        val result = if (soap == null) Soap.fault(402, "Invalid Args") else renderer.handle(soap)
        return xml(result.httpStatus, result.body)
    }

    // Subscriptions are accepted so senders proceed, but no event notifications are sent.
    private fun event(method: String, service: String): DlnaHttpResponse {
        if (DlnaServices.byName(service) == null) return notFound()
        return when (method) {
            "SUBSCRIBE" -> DlnaHttpResponse(
                200,
                mapOf("SID" to "uuid:${randomId()}", "TIMEOUT" to "Second-1800"),
            )
            "UNSUBSCRIBE" -> DlnaHttpResponse(200)
            else -> DlnaHttpResponse(405, mapOf("Allow" to "SUBSCRIBE, UNSUBSCRIBE"))
        }
    }

    private fun xml(status: Int, body: String) =
        DlnaHttpResponse(status, mapOf("Content-Type" to "text/xml; charset=\"utf-8\""), body)

    private fun notFound() = DlnaHttpResponse(404)
}
