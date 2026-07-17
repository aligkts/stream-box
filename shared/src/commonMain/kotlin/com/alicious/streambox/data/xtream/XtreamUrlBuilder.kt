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

    private fun encode(value: String): String = buildString(value.length) {
        for (ch in value) {
            when {
                ch.isLetterOrDigit() || ch in ".-*_" -> append(ch)
                ch == ' ' -> append("%20")
                else -> append('%').append(ch.code.toString(16).uppercase().padStart(2, '0'))
            }
        }
    }
}
