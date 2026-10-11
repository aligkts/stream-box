package com.alicious.streambox.dlna

data class SoapRequest(
    /** "avtransport", "rendering" or "connection". */
    val service: String,
    val action: String,
    val args: Map<String, String>,
)

data class SoapResult(val httpStatus: Int, val body: String)

/**
 * Minimal SOAP for UPnP control. Requests are small and flat (one action element whose
 * children are escaped text), so they are read with string matching rather than an XML parser.
 */
object Soap {
    private const val ENVELOPE_OPEN =
        """<?xml version="1.0" encoding="utf-8"?>""" +
            """<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" """ +
            """s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/"><s:Body>"""
    private const val ENVELOPE_CLOSE = "</s:Body></s:Envelope>"

    private val argument = Regex("""<([A-Za-z0-9_]+)(?:\s[^>]*)?(?:/>|>(.*?)</\1\s*>)""", RegexOption.DOT_MATCHES_ALL)

    fun parse(soapActionHeader: String?, body: String): SoapRequest? {
        val header = soapActionHeader?.trim()?.trim('"') ?: return null
        val type = header.substringBeforeLast('#', missingDelimiterValue = "")
        val action = header.substringAfterLast('#', missingDelimiterValue = "")
        if (type.isEmpty() || action.isEmpty()) return null
        val service = DlnaServices.byType(type) ?: return null

        val element = Regex(
            """<(?:[A-Za-z0-9_]+:)?${Regex.escape(action)}(?:\s[^>]*)?>(.*?)</(?:[A-Za-z0-9_]+:)?${Regex.escape(action)}\s*>""",
            RegexOption.DOT_MATCHES_ALL,
        ).find(body) ?: return null

        val args = argument.findAll(element.groupValues[1]).associate { match ->
            match.groupValues[1] to unescape(match.groupValues[2])
        }
        return SoapRequest(service.name, action, args)
    }

    fun response(service: String, action: String, values: Map<String, String> = emptyMap()): SoapResult {
        val type = DlnaServices.byName(service)?.type.orEmpty()
        val body = buildString {
            append(ENVELOPE_OPEN)
            append("""<u:${action}Response xmlns:u="$type">""")
            values.forEach { (name, value) -> append("<$name>${escape(value)}</$name>") }
            append("</u:${action}Response>")
            append(ENVELOPE_CLOSE)
        }
        return SoapResult(200, body)
    }

    fun fault(code: Int, description: String): SoapResult {
        val body = buildString {
            append(ENVELOPE_OPEN)
            append("<s:Fault><faultcode>s:Client</faultcode><faultstring>UPnPError</faultstring><detail>")
            append("""<UPnPError xmlns="urn:schemas-upnp-org:control-1-0">""")
            append("<errorCode>$code</errorCode><errorDescription>${escape(description)}</errorDescription>")
            append("</UPnPError></detail></s:Fault>")
            append(ENVELOPE_CLOSE)
        }
        return SoapResult(500, body)
    }

    fun escape(text: String): String = text
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")

    /** Reverses one level of XML escaping. `&amp;` is handled last so `&amp;lt;` becomes `&lt;`. */
    fun unescape(text: String): String = text
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
        .replace("&amp;", "&")
}
