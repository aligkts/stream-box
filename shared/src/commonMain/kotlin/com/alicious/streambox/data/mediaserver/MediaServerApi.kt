package com.alicious.streambox.data.mediaserver

import com.alicious.streambox.domain.mediaserver.MediaNode
import com.alicious.streambox.domain.mediaserver.MediaNodeKind
import com.alicious.streambox.domain.mediaserver.MediaPage
import com.alicious.streambox.domain.mediaserver.MediaServerConnection
import com.alicious.streambox.domain.mediaserver.playbackOrder
import com.alicious.streambox.domain.model.MediaServerKind
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.content.TextContent
import io.ktor.http.encodeURLParameter
import io.ktor.http.encodeURLPathPart
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.io.IOException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

data class MediaServerInfo(val kind: MediaServerKind, val serverName: String)

data class MediaServerAuth(val userId: String, val userName: String, val token: String) {
    override fun toString(): String = "MediaServerAuth(<redacted>)"
}

/** Message carries only the status code: never a URL, token or user id. */
class MediaServerHttpException(val code: Int) : Exception("Media server HTTP $code")

class NotAMediaServerException : Exception("Not a Jellyfin or Emby server")

/** Network failure or timeout. Fixed message and no cause: transport errors name the host and path. */
class MediaServerUnreachableException : Exception("Media server unreachable")

/** Reply could not be understood. Fixed message and no cause: decode errors quote the body (which may hold a token). */
class MediaServerProtocolException : Exception("Media server reply not understood")

/**
 * One client for Jellyfin and Emby. Every request sends `Authorization` and
 * `X-Emby-Authorization` with the same `MediaBrowser ...` value; signed-in requests add
 * `Token="..."` and `X-Emby-Token`. Nothing here logs. Report calls throw on failure;
 * the caller (the progress reporter) drops those failures silently.
 */
class MediaServerApi(
    private val httpClient: HttpClient,
    private val appVersion: String,
    private val deviceName: String,
) {
    suspend fun publicInfo(baseUrl: String): MediaServerInfo = guarded {
        val response = httpClient.get("$baseUrl/System/Info/Public") { authHeaders(deviceId = null, token = null) }
        val code = response.status.value
        if (code >= 500) throw MediaServerHttpException(code)
        if (!response.status.isSuccess()) throw NotAMediaServerException()
        val dto = try {
            json.decodeFromString<PublicInfoDto>(response.bodyAsText())
        } catch (_: SerializationException) {
            throw NotAMediaServerException()
        } catch (_: IllegalArgumentException) {
            throw NotAMediaServerException()
        }
        val product = dto.productName.orEmpty()
        val kind = when {
            product.contains("Jellyfin", ignoreCase = true) -> MediaServerKind.JELLYFIN
            product.contains("Emby", ignoreCase = true) -> MediaServerKind.EMBY
            else -> throw NotAMediaServerException()
        }
        MediaServerInfo(kind, dto.serverName.orEmpty())
    }

    /** Credentials go only in the JSON body, never in the URL. [kind] is kept for symmetry with the caller. */
    suspend fun authenticate(
        baseUrl: String,
        @Suppress("UNUSED_PARAMETER") kind: MediaServerKind,
        deviceId: String,
        username: String,
        password: String,
    ): MediaServerAuth = guarded {
        val response = httpClient.post("$baseUrl/Users/AuthenticateByName") {
            authHeaders(deviceId, token = null)
            jsonBody(json.encodeToString(AuthenticateByNameDto.serializer(), AuthenticateByNameDto(username, password)))
        }
        ensureSuccess(response)
        val dto = decode<AuthResultDto>(response)
        val userId = dto.user?.id?.takeIf { it.isNotBlank() }
        val token = dto.accessToken?.takeIf { it.isNotBlank() }
        if (userId == null || token == null) throw MediaServerProtocolException()
        MediaServerAuth(userId = userId, userName = dto.user.name ?: username, token = token)
    }

    suspend fun libraries(c: MediaServerConnection): List<MediaNode> =
        getItems(c, "/Users/${c.userId.encodeURLPathPart()}/Views") {}.items.mapNotNull { it.toMediaNode() }

    suspend fun continueWatching(c: MediaServerConnection): List<MediaNode> =
        getItems(c, "/Users/${c.userId.encodeURLPathPart()}/Items/Resume") {
            parameter("Limit", 20)
            parameter("Fields", FIELDS)
        }.items.mapNotNull { it.toMediaNode() }

    suspend fun children(c: MediaServerConnection, parent: MediaNode, startIndex: Int): MediaPage {
        val season = parent.kind == MediaNodeKind.SEASON
        val result = getItems(c, "/Users/${c.userId.encodeURLPathPart()}/Items") {
            parameter("ParentId", parent.id)
            parameter("Fields", FIELDS)
            parameter("EnableImages", false)
            parameter("SortBy", if (season) "ParentIndexNumber,IndexNumber,SortName" else "SortName")
            parameter("StartIndex", startIndex)
            parameter("Limit", PAGE_SIZE)
        }
        val nodes = result.items.mapNotNull { it.toMediaNode() }
        // Keep episode order right even if a server ignores SortBy.
        val items = if (season) nodes.sortedWith(playbackOrder) else nodes
        return MediaPage(items = items, total = result.totalRecordCount ?: (startIndex + result.items.size))
    }

    suspend fun reportStart(c: MediaServerConnection, itemId: String, positionMillis: Long, playSessionId: String) =
        report(c, "/Sessions/Playing", itemId, positionMillis, paused = false, playSessionId)

    suspend fun reportProgress(
        c: MediaServerConnection,
        itemId: String,
        positionMillis: Long,
        paused: Boolean,
        playSessionId: String,
    ) = report(c, "/Sessions/Playing/Progress", itemId, positionMillis, paused, playSessionId)

    suspend fun reportStopped(c: MediaServerConnection, itemId: String, positionMillis: Long, playSessionId: String) =
        report(c, "/Sessions/Playing/Stopped", itemId, positionMillis, paused = false, playSessionId)

    suspend fun logout(c: MediaServerConnection): Unit = guarded {
        val response = httpClient.post("${c.baseUrl}/Sessions/Logout") { authHeaders(c.deviceId, c.token) }
        ensureSuccess(response)
    }

    private suspend fun report(
        c: MediaServerConnection,
        path: String,
        itemId: String,
        positionMillis: Long,
        paused: Boolean,
        playSessionId: String,
    ): Unit = guarded {
        val body = PlaybackReportDto(
            itemId = itemId,
            positionTicks = positionMillis.coerceAtLeast(0) * TICKS_PER_MILLI,
            isPaused = paused,
            playSessionId = playSessionId,
        )
        val response = httpClient.post("${c.baseUrl}$path") {
            authHeaders(c.deviceId, c.token)
            jsonBody(json.encodeToString(PlaybackReportDto.serializer(), body))
        }
        ensureSuccess(response)
    }

    private suspend fun getItems(
        c: MediaServerConnection,
        path: String,
        block: HttpRequestBuilder.() -> Unit,
    ): ItemsResultDto = guarded {
        val response = httpClient.get("${c.baseUrl}$path") {
            authHeaders(c.deviceId, c.token)
            block()
        }
        ensureSuccess(response)
        decode(response)
    }

    /**
     * The one error boundary for every call: transport and decode exceptions are replaced by
     * fixed-message exceptions without a cause, so no URL, user id or token can escape in a message.
     */
    private suspend inline fun <T> guarded(crossinline block: suspend () -> T): T = try {
        block()
    } catch (_: TimeoutCancellationException) {
        throw MediaServerUnreachableException()
    } catch (e: CancellationException) {
        throw e
    } catch (_: HttpRequestTimeoutException) {
        throw MediaServerUnreachableException()
    } catch (_: IOException) {
        throw MediaServerUnreachableException()
    } catch (_: SerializationException) {
        throw MediaServerProtocolException()
    } catch (_: IllegalArgumentException) {
        throw MediaServerProtocolException()
    }

    private fun HttpRequestBuilder.authHeaders(deviceId: String?, token: String?) {
        val value = buildString {
            append("MediaBrowser Client=\"StreamBox\"")
            append(", Device=\"").append(headerValue(deviceName)).append('"')
            append(", DeviceId=\"").append(headerValue(deviceId ?: "")).append('"')
            append(", Version=\"").append(headerValue(appVersion)).append('"')
            if (token != null) append(", Token=\"").append(headerValue(token)).append('"')
        }
        header(HttpHeaders.Authorization, value)
        header("X-Emby-Authorization", value)
        if (token != null) header("X-Emby-Token", headerValue(token))
        header(HttpHeaders.Accept, "application/json")
    }

    private fun HttpRequestBuilder.jsonBody(text: String) {
        setBody(TextContent(text, ContentType.Application.Json))
    }

    private suspend inline fun <reified T> decode(response: HttpResponse): T =
        json.decodeFromString<T>(response.bodyAsText())

    private fun ensureSuccess(response: HttpResponse) {
        if (!response.status.isSuccess()) throw MediaServerHttpException(response.status.value)
    }

    private companion object {
        const val FIELDS = "UserData,RunTimeTicks"
        const val PAGE_SIZE = 100
        val json = Json {
            ignoreUnknownKeys = true
            isLenient = true
            coerceInputValues = true
        }

        /** URL-encoded, as Jellyfin's own clients do: keeps the header ASCII and free of quotes and commas. */
        fun headerValue(value: String): String = value.encodeURLParameter()
    }
}

/** [ACCOUNT_REJECTED]: an Xtream panel refused the stored account; it is fixed in the source settings. */
enum class MediaServerError { WRONG_CREDENTIALS, NOT_A_SERVER, UNREACHABLE, SIGN_IN_AGAIN, ACCOUNT_REJECTED, FAILED }

/** Maps a failure to a fixed category; the exception's message (which may hold a URL) is never used. */
fun mediaServerErrorText(e: Throwable, duringSignIn: Boolean = false): MediaServerError = when (e) {
    is MediaServerHttpException -> when {
        e.code == 401 && duringSignIn -> MediaServerError.WRONG_CREDENTIALS
        e.code == 401 -> MediaServerError.SIGN_IN_AGAIN
        else -> MediaServerError.FAILED
    }
    is NotAMediaServerException -> MediaServerError.NOT_A_SERVER
    is MediaServerUnreachableException -> MediaServerError.UNREACHABLE
    is MediaServerProtocolException -> MediaServerError.FAILED
    is HttpRequestTimeoutException, is TimeoutCancellationException, is IOException -> MediaServerError.UNREACHABLE
    else -> MediaServerError.FAILED
}
