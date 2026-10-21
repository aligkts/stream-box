package com.alicious.streambox.domain.playlist

import io.ktor.http.URLProtocol
import io.ktor.http.Url

/** Called only after an explicit Paste. Returns one bounded URL, never extracts a link from prose. */
fun copiedM3uUrl(text: String?): String? {
    if (text == null || text.length > 8192) return null
    val value = text.trim()
    if (value.isEmpty() || value.length > 4096 || value.any { it.isWhitespace() || it.code < 32 || it.code == 127 }) return null
    if (!value.startsWith("http://", true) && !value.startsWith("https://", true)) return null
    // Ktor tolerates malformed authority forms; require an explicit nonempty authority as well.
    val authority = value.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#')
    if (authority.isBlank() || '@' in authority || '\\' in value) return null
    val url = try { Url(value) } catch (_: Exception) { return null }
    if (url.protocol !in listOf(URLProtocol.HTTP, URLProtocol.HTTPS) || url.host.isBlank() || url.user != null || url.password != null) return null
    val path = url.encodedPath.lowercase()
    val export = url.parameters["type"]?.lowercase() in listOf("m3u", "m3u_plus")
    return value.takeIf { path.endsWith(".m3u") || path.endsWith(".m3u8") || export }
}
