package com.alicious.streambox.data.xtream

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.statement.HttpResponse
import io.ktor.http.isSuccess

class XtreamApi(
    private val httpClient: HttpClient,
) {
    suspend fun authenticate(serverUrl: String, username: String, password: String): XtreamAuthResponse {
        val url = XtreamUrlBuilder.playerApiUrl(serverUrl, username, password)
        val response = httpClient.get(url)
        ensureSuccess(response)
        return response.body()
    }

    suspend fun getLiveCategories(
        serverUrl: String,
        username: String,
        password: String,
    ): List<XtreamLiveCategoryDto> {
        val url = XtreamUrlBuilder.playerApiUrl(
            serverUrl,
            username,
            password,
            action = "get_live_categories",
        )
        val response = httpClient.get(url)
        ensureSuccess(response)
        return response.body()
    }

    suspend fun getLiveStreams(
        serverUrl: String,
        username: String,
        password: String,
    ): List<XtreamLiveStreamDto> {
        val url = XtreamUrlBuilder.playerApiUrl(
            serverUrl,
            username,
            password,
            action = "get_live_streams",
        )
        val response = httpClient.get(url)
        ensureSuccess(response)
        return response.body()
    }

    private fun ensureSuccess(response: HttpResponse) {
        if (!response.status.isSuccess()) {
            throw XtreamHttpException(response.status.value)
        }
    }
}

class XtreamHttpException(val code: Int) : Exception("XTREAM HTTP $code")
