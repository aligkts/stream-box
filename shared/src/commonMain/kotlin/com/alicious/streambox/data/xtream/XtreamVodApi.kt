package com.alicious.streambox.data.xtream

import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.io.IOException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement

/** Message carries only the status code: never a URL or credential. */
class XtreamVodHttpException(val code: Int) : Exception("Xtream HTTP $code")

/** Network failure or timeout. Fixed message and no cause: transport errors name the host and path. */
class XtreamVodUnreachableException : Exception("Xtream server unreachable")

/** Reply could not be understood. Fixed message and no cause: decode errors quote the body. */
class XtreamVodProtocolException : Exception("Xtream reply not understood")

/**
 * Movie and series catalogue calls. The request URL holds the username and password, so every
 * failure goes through [guarded], which replaces it with a fixed-message exception without a cause.
 */
class XtreamVodApi(private val httpClient: HttpClient) {
    suspend fun vodCategories(a: XtreamAccount): List<XtreamCategory> =
        XtreamVodParser.categories(fetch(a, "get_vod_categories"))

    suspend fun vodStreams(a: XtreamAccount, categoryId: String): List<XtreamVod> =
        XtreamVodParser.vodStreams(fetch(a, "get_vod_streams", "category_id" to categoryId))

    suspend fun seriesCategories(a: XtreamAccount): List<XtreamCategory> =
        XtreamVodParser.categories(fetch(a, "get_series_categories"))

    suspend fun series(a: XtreamAccount, categoryId: String): List<XtreamSeries> =
        XtreamVodParser.series(fetch(a, "get_series", "category_id" to categoryId))

    suspend fun seriesInfo(a: XtreamAccount, seriesId: String): XtreamSeriesInfo =
        XtreamVodParser.seriesInfo(fetch(a, "get_series_info", "series_id" to seriesId))

    private suspend fun fetch(a: XtreamAccount, action: String, extra: Pair<String, String>? = null): JsonElement =
        guarded {
            var url = XtreamUrlBuilder.playerApiUrl(a.baseUrl, a.username, a.password, action)
            if (extra != null) url += "&${extra.first}=${XtreamUrlBuilder.encode(extra.second)}"
            val response = httpClient.get(url)
            if (!response.status.isSuccess()) throw XtreamVodHttpException(response.status.value)
            json.parseToJsonElement(response.bodyAsText())
        }

    private suspend inline fun <T> guarded(crossinline block: suspend () -> T): T = try {
        block()
    } catch (_: TimeoutCancellationException) {
        throw XtreamVodUnreachableException()
    } catch (e: CancellationException) {
        throw e
    } catch (_: HttpRequestTimeoutException) {
        throw XtreamVodUnreachableException()
    } catch (_: IOException) {
        throw XtreamVodUnreachableException()
    } catch (_: SerializationException) {
        throw XtreamVodProtocolException()
    } catch (_: IllegalArgumentException) {
        throw XtreamVodProtocolException()
    }

    private companion object {
        val json = Json { isLenient = true }
    }
}
