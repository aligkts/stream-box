package com.alicious.streambox.util

/**
 * Maps technical failures to short, non-crashing user-facing copy.
 * Never include credentials or full stream URLs with tokens.
 */
object UserFacingErrors {
    fun network(raw: String?): String {
        val message = raw?.trim().orEmpty()
        return when {
            message.isEmpty() -> "Network request failed. Check your connection and try again."
            message.contains("timeout", ignoreCase = true) -> "Request timed out. Try again."
            message.contains("Unable to resolve host", ignoreCase = true) ||
                message.contains("UnknownHost", ignoreCase = true) ->
                "Could not reach the server. Check the URL or your connection."
            message.contains("Cleartext", ignoreCase = true) ->
                "This server uses HTTP. If it fails, ask your provider for an HTTPS link."
            else -> "Network request failed. Try again."
        }
    }

    fun http(code: Int): String = when (code) {
        401, 403 -> "Access denied (HTTP $code). Check credentials."
        404 -> "Playlist not found (HTTP 404)."
        in 500..599 -> "Provider server error (HTTP $code). Try later."
        else -> "Server returned HTTP $code."
    }

    fun playback(raw: String?): String {
        val message = raw?.trim().orEmpty()
        return when {
            message.isEmpty() -> "Playback failed. Try another channel or retry."
            message.contains("Source error", ignoreCase = true) ->
                "Stream unavailable. The link may be expired or blocked."
            message.contains("timeout", ignoreCase = true) ->
                "Stream timed out. Check your connection."
            else -> "Playback failed. Try again."
        }
    }

    fun unexpected(raw: String?): String =
        raw?.trim()?.takeIf { it.isNotEmpty() && it.length < 120 }
            ?: "Something went wrong. Try again."
}
