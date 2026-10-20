package com.alicious.streambox.data.xtream

/**
 * Normalizes user-entered XTREAM server hosts and builds playable live URLs.
 */
object XtreamUrlBuilder {
    fun normalizeBaseUrl(input: String): String? {
        var value = input.trim()
        if (value.isEmpty()) return null

        value = value.substringBefore('#').substringBefore('?').trim()
        if (!value.contains("://")) {
            value = "http://$value"
        }

        val lower = value.lowercase()
        val apiIndex = lower.indexOf("/player_api.php")
        if (apiIndex >= 0) {
            value = value.substring(0, apiIndex)
        }
        val getIndex = lower.indexOf("/get.php")
        if (getIndex >= 0) {
            value = value.substring(0, getIndex)
        }

        while (value.endsWith('/')) {
            value = value.dropLast(1)
        }
        return value.takeIf { it.contains("://") && it.length > "http://".length }
    }

    fun playerApiUrl(baseUrl: String, username: String, password: String, action: String? = null): String {
        val base = normalizeBaseUrl(baseUrl) ?: baseUrl.trim().trimEnd('/')
        val encodedUser = encode(username)
        val encodedPass = encode(password)
        val root = "$base/player_api.php?username=$encodedUser&password=$encodedPass"
        return if (action.isNullOrBlank()) root else "$root&action=$action"
    }

    /**
     * Live stream path used by most XTREAM panels.
     * Prefer `m3u8` for broader player compatibility; callers may override [extension].
     */
    fun liveStreamUrl(
        baseUrl: String,
        username: String,
        password: String,
        streamId: String,
        extension: String = "m3u8",
    ): String {
        val base = normalizeBaseUrl(baseUrl) ?: baseUrl.trim().trimEnd('/')
        val ext = extension.trim().removePrefix(".")
        return "$base/live/${encode(username)}/${encode(password)}/$streamId.$ext"
    }

    /** `{base}/movie/{user}/{pass}/{streamId}.{ext}`; a blank [extension] means `mp4`. */
    fun movieUrl(baseUrl: String, username: String, password: String, streamId: String, extension: String?): String =
        vodUrl("movie", baseUrl, username, password, streamId, extension)

    /** `{base}/series/{user}/{pass}/{episodeId}.{ext}`; a blank [extension] means `mp4`. */
    fun episodeUrl(baseUrl: String, username: String, password: String, episodeId: String, extension: String?): String =
        vodUrl("series", baseUrl, username, password, episodeId, extension)

    private fun vodUrl(
        kind: String,
        baseUrl: String,
        username: String,
        password: String,
        id: String,
        extension: String?,
    ): String {
        val base = normalizeBaseUrl(baseUrl) ?: baseUrl.trim().trimEnd('/')
        val ext = extension.orEmpty().trim().removePrefix(".").ifEmpty { "mp4" }
        return "$base/$kind/${encode(username)}/${encode(password)}/${encode(id)}.${encode(ext)}"
    }

    /**
     * Percent-encodes [value] for a URL path segment or query value: unreserved ASCII (`A-Z a-z 0-9 . - * _`) stays
     * as is, a space becomes `%20`, and every other character becomes the `%XX` escapes of its UTF-8 bytes.
     */
    internal fun encode(value: String): String = buildString(value.length) {
        for (byte in value.encodeToByteArray()) {
            val b = byte.toInt() and 0xFF
            val ch = b.toChar()
            when {
                ch in 'A'..'Z' || ch in 'a'..'z' || ch in '0'..'9' || ch in ".-*_" -> append(ch)
                else -> append('%').append(HEX[b shr 4]).append(HEX[b and 0x0F])
            }
        }
    }

    private const val HEX = "0123456789ABCDEF"
}
