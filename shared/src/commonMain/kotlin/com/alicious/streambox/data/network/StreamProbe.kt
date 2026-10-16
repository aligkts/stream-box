package com.alicious.streambox.data.network

import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import io.ktor.utils.io.readRemaining
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.io.readByteArray

/** Answers whether a stream responds. Null means it cannot be checked (not HTTP). */
fun interface StreamProbe {
    suspend fun check(url: String, userAgent: String?): Boolean?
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
        val scheme = url.substringBefore("://", missingDelimiterValue = "").lowercase()
        if (scheme != "http" && scheme != "https") return null
        val manifest = url.substringBefore('?').lowercase().endsWith(".m3u8")
        return try {
            withTimeoutOrNull(timeoutMillis) {
                client.prepareGet(url) {
                    userAgent?.let { header(HttpHeaders.UserAgent, it) }
                    if (!manifest) header(HttpHeaders.Range, "bytes=0-2047")
                    timeout {
                        requestTimeoutMillis = timeoutMillis
                        connectTimeoutMillis = timeoutMillis
                        socketTimeoutMillis = timeoutMillis
                    }
                }.execute { response ->
                    when {
                        !response.status.isSuccess() -> false
                        !manifest -> true
                        else -> {
                            val head = response.bodyAsChannel().readRemaining(2048).readByteArray().decodeToString()
                            head.trimStart('﻿', ' ', '\t', '\r', '\n').startsWith("#EXTM3U")
                        }
                    }
                }
            } ?: false
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            false
        }
    }
}
