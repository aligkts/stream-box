package com.alicious.streambox.data.network

import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.utils.io.readRemaining
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.io.readByteArray

/** What a probe learned about a stream. */
enum class ProbeOutcome { Available, Unavailable, ConnectionLimit, NotCheckable }

/**
 * Statuses that mean the server refused us rather than the stream being dead: Xtream panels
 * answer "max connections" and expired or wrong credentials with 401/403, 429 is a rate limit
 * and 509 a bandwidth or connection limit.
 */
internal val CONNECTION_LIMIT_STATUSES = setOf(401, 403, 429, 509)

private val CONNECTION_LIMIT_PHRASES = listOf("max connections", "maximum connections", "max_connections", "connection limit")

/** Whether the first 2 KiB of the answer matter for [classifyProbeResponse]. */
internal fun shouldReadBody(status: Int, contentType: String?, manifest: Boolean): Boolean =
    status !in 200..299 || manifest || contentType?.startsWith("text/", ignoreCase = true) == true

/**
 * The pre-classification M3U decision, kept exactly: success status, and for a manifest a
 * `#EXTM3U` head. No phrase detection and no body read for non-manifests.
 */
internal fun legacyCheckResult(status: Int, manifest: Boolean, head: String?): Boolean = when {
    status !in 200..299 -> false
    !manifest -> true
    else -> head?.trimStart('\uFEFF', ' ', '\t', '\r', '\n')?.startsWith("#EXTM3U") == true
}

/**
 * Pure classification of an HTTP answer. [bodyHead] is the first 2 KiB, only read when the status
 * is not 2xx, the content type is a `text/` type or the URL is a manifest; otherwise it may be null.
 */
internal fun classifyProbeResponse(status: Int, contentType: String?, bodyHead: String?, manifest: Boolean): ProbeOutcome {
    if (status in CONNECTION_LIMIT_STATUSES) return ProbeOutcome.ConnectionLimit
    if (shouldReadBody(status, contentType, manifest) && bodyHead != null && CONNECTION_LIMIT_PHRASES.any { bodyHead.contains(it, ignoreCase = true) }) {
        return ProbeOutcome.ConnectionLimit
    }
    return when {
        status !in 200..299 -> ProbeOutcome.Unavailable
        manifest -> if (bodyHead?.trimStart('\uFEFF', ' ', '\t', '\r', '\n')?.startsWith("#EXTM3U") == true) {
            ProbeOutcome.Available
        } else {
            ProbeOutcome.Unavailable
        }
        else -> ProbeOutcome.Available
    }
}

/** Answers whether a stream responds. Null means it cannot be checked (not HTTP). */
fun interface StreamProbe {
    suspend fun check(url: String, userAgent: String?): Boolean?

    /** Classified answer; the default derives from [check] and cannot tell a connection limit. */
    suspend fun probe(url: String, userAgent: String?): ProbeOutcome = when (check(url, userAgent)) {
        true -> ProbeOutcome.Available
        false -> ProbeOutcome.Unavailable
        null -> ProbeOutcome.NotCheckable
    }
}

/**
 * Opens the stream briefly and closes it: an HLS manifest must start with `#EXTM3U`, anything
 * else only needs a successful status. Never logs the URL, which may carry credentials.
 */
class HttpStreamProbe(
    private val client: HttpClient,
    private val timeoutMillis: Long = 8_000,
) : StreamProbe {

    override suspend fun check(url: String, userAgent: String?): Boolean? {
        if (!isHttp(url)) return null
        return try {
            execute(url, userAgent) { status, _, manifest, readHead ->
                legacyCheckResult(status, manifest, if (manifest && status in 200..299) readHead() else null)
            } ?: false
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            false
        }
    }

    private fun isHttp(url: String): Boolean {
        val scheme = url.substringBefore("://", missingDelimiterValue = "").lowercase()
        return scheme == "http" || scheme == "https"
    }

    private suspend fun <T> execute(
        url: String,
        userAgent: String?,
        handle: suspend (status: Int, contentType: String?, manifest: Boolean, readHead: suspend () -> String) -> T,
    ): T? {
        val manifest = url.substringBefore('?').lowercase().endsWith(".m3u8")
        return withTimeoutOrNull(timeoutMillis) {
            client.prepareGet(url) {
                userAgent?.let { header(HttpHeaders.UserAgent, it) }
                if (!manifest) header(HttpHeaders.Range, "bytes=0-2047")
                timeout {
                    requestTimeoutMillis = timeoutMillis
                    connectTimeoutMillis = timeoutMillis
                    socketTimeoutMillis = timeoutMillis
                }
            }.execute { response ->
                handle(response.status.value, response.contentType()?.toString(), manifest) {
                    response.bodyAsChannel().readRemaining(2048).readByteArray().decodeToString()
                }
            }
        }
    }

    override suspend fun probe(url: String, userAgent: String?): ProbeOutcome {
        if (!isHttp(url)) return ProbeOutcome.NotCheckable
        return try {
            execute(url, userAgent) { status, contentType, manifest, readHead ->
                val head = if (shouldReadBody(status, contentType, manifest)) readHead() else null
                classifyProbeResponse(status, contentType, head, manifest)
            } ?: ProbeOutcome.Unavailable
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            ProbeOutcome.Unavailable
        }
    }
}
