package com.alicious.streambox.data.mediaserver

import com.alicious.streambox.domain.mediaserver.MediaServerConnection
import com.alicious.streambox.domain.model.MediaServerKind
import io.ktor.http.encodeURLParameter
import io.ktor.http.encodeURLPathPart

/**
 * Stream URLs carry the token as a query parameter, because the players cannot be relied on
 * to send custom headers. The returned strings are secret: never log them.
 */
object MediaServerUrls {
    private val hostPattern = Regex("^[A-Za-z0-9._~%\\-]+$|^\\[[0-9A-Fa-f:.]+]$")

    /**
     * Turns what a user typed into `scheme://host[:port][/path]` with no trailing slash, or null.
     * A bare host gets `http://`; a pasted web-UI link (`.../web/...`) is cut back to its base.
     */
    fun normalizeBaseUrl(input: String): String? {
        var text = input.trim()
        if (text.isEmpty() || text.any { it.isWhitespace() }) return null
        val schemeEnd = text.indexOf("://")
        val scheme: String
        if (schemeEnd >= 0) {
            scheme = text.substring(0, schemeEnd).lowercase()
            if (scheme != "http" && scheme != "https") return null
            text = text.substring(schemeEnd + 3)
        } else {
            scheme = "http"
        }
        text = text.substringBefore('#').substringBefore('?')
        val slash = text.indexOf('/')
        val authority = if (slash >= 0) text.substring(0, slash) else text
        var path = if (slash >= 0) text.substring(slash) else ""
        if (authority.isEmpty() || authority.contains('@')) return null
        val host: String
        val port: String?
        if (authority.startsWith("[")) {
            val close = authority.indexOf(']')
            if (close < 0) return null
            host = authority.substring(0, close + 1)
            val rest = authority.substring(close + 1)
            port = when {
                rest.isEmpty() -> null
                rest.startsWith(":") -> rest.substring(1)
                else -> return null
            }
        } else {
            host = authority.substringBefore(':')
            port = if (authority.contains(':')) authority.substringAfter(':') else null
        }
        if (host.isEmpty() || !hostPattern.matches(host)) return null
        if (port != null && (port.isEmpty() || port.length > 5 || !port.all { it.isDigit() } || port.toInt() !in 1..65535)) {
            return null
        }
        val segments = path.split('/').filter { it.isNotEmpty() }
        val webIndex = segments.indexOfFirst { it.equals("web", ignoreCase = true) }
        val kept = if (webIndex >= 0) segments.take(webIndex) else segments
        path = if (kept.isEmpty()) "" else kept.joinToString("/", prefix = "/")
        return buildString {
            append(scheme).append("://").append(host)
            if (port != null) append(':').append(port)
            append(path)
        }
    }

    fun direct(c: MediaServerConnection, itemId: String): String =
        "${c.baseUrl}/Videos/${itemId.encodeURLPathPart()}/stream?static=true&${tokenParam(c)}"

    fun transcode(c: MediaServerConnection, itemId: String, playSessionId: String): String {
        val id = itemId.encodeURLParameter()
        return "${c.baseUrl}/Videos/${itemId.encodeURLPathPart()}/master.m3u8" +
            "?MediaSourceId=$id" +
            "&VideoCodec=h264&AudioCodec=aac&TranscodingMaxAudioChannels=2&SegmentContainer=ts" +
            "&DeviceId=${c.deviceId.encodeURLParameter()}" +
            "&PlaySessionId=${playSessionId.encodeURLParameter()}" +
            "&${tokenParam(c)}"
    }

    private fun tokenParam(c: MediaServerConnection): String {
        val key = when (c.kind) {
            MediaServerKind.JELLYFIN -> "ApiKey"
            MediaServerKind.EMBY -> "api_key"
        }
        return "$key=${c.token.encodeURLParameter()}"
    }
}
