package com.alicious.streambox.data.m3u

data class ParsedM3uChannel(
    val name: String,
    val url: String,
    val logoUrl: String? = null,
    val groupTitle: String? = null,
)

data class ParsedM3u(
    val channels: List<ParsedM3uChannel>,
)

/**
 * Parses M3U / M3U8 playlist text into channel entries.
 * Supports `#EXTINF` attributes: `tvg-logo`, `group-title`, and the display name after the comma.
 */
class M3uParser {
    fun parse(content: String, baseUrl: String? = null): ParsedM3u {
        val text = content.removePrefix("\uFEFF")
        val lines = text.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toList()

        val channels = mutableListOf<ParsedM3uChannel>()
        var pendingInfo: ExtInf? = null

        for (line in lines) {
            when {
                line.startsWith("#EXTM3U", ignoreCase = true) -> Unit
                line.startsWith("#EXTINF", ignoreCase = true) -> {
                    pendingInfo = parseExtInf(line)
                }
                line.startsWith("#") -> Unit // ignore other directives
                else -> {
                    val info = pendingInfo
                    pendingInfo = null
                    val url = resolveUrl(line, baseUrl) ?: continue
                    val name = info?.name?.takeIf { it.isNotBlank() } ?: url
                    channels += ParsedM3uChannel(
                        name = name,
                        url = url,
                        logoUrl = info?.logoUrl?.let { resolveUrl(it, baseUrl) },
                        groupTitle = info?.groupTitle?.takeIf { it.isNotBlank() },
                    )
                }
            }
        }

        return ParsedM3u(channels = channels)
    }

    private data class ExtInf(
        val name: String,
        val logoUrl: String?,
        val groupTitle: String?,
    )

    private fun parseExtInf(line: String): ExtInf {
        // #EXTINF:-1 tvg-logo="..." group-title="News",Channel Name
        val afterPrefix = line.substringAfter(':', missingDelimiterValue = line)
        val commaIndex = afterPrefix.lastIndexOf(',')
        val (attrsPart, namePart) = if (commaIndex >= 0) {
            afterPrefix.substring(0, commaIndex) to afterPrefix.substring(commaIndex + 1).trim()
        } else {
            afterPrefix to ""
        }

        return ExtInf(
            name = namePart.ifBlank { attrsPart.trim() },
            logoUrl = readAttr(attrsPart, "tvg-logo"),
            groupTitle = readAttr(attrsPart, "group-title"),
        )
    }

    private fun readAttr(attrs: String, key: String): String? {
        val patterns = listOf(
            Regex("""$key="([^"]*)""", RegexOption.IGNORE_CASE),
            Regex("""$key='([^']*)'""", RegexOption.IGNORE_CASE),
        )
        for (pattern in patterns) {
            val match = pattern.find(attrs) ?: continue
            return match.groupValues[1].trim().ifBlank { null }
        }
        return null
    }

    private fun resolveUrl(raw: String, baseUrl: String?): String? {
        val value = raw.trim()
        if (value.isEmpty()) return null
        if (value.startsWith("http://", ignoreCase = true) ||
            value.startsWith("https://", ignoreCase = true) ||
            value.startsWith("rtmp://", ignoreCase = true) ||
            value.startsWith("rtsp://", ignoreCase = true) ||
            value.startsWith("udp://", ignoreCase = true)
        ) {
            return value
        }
        if (baseUrl.isNullOrBlank()) return value
        return try {
            joinUrl(baseUrl, value)
        } catch (_: Exception) {
            value
        }
    }

    private fun joinUrl(base: String, relative: String): String {
        if (relative.startsWith("/")) {
            val schemeEnd = base.indexOf("://")
            if (schemeEnd < 0) return relative
            val authorityStart = schemeEnd + 3
            val pathStart = base.indexOf('/', authorityStart).let { if (it < 0) base.length else it }
            return base.substring(0, pathStart) + relative
        }
        val slash = base.lastIndexOf('/')
        return if (slash >= 0) base.substring(0, slash + 1) + relative else relative
    }
}
