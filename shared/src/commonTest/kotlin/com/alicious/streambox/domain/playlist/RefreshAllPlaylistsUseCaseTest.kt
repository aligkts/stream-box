package com.alicious.streambox.domain.playlist

import com.alicious.streambox.data.xtream.XtreamApi
import com.alicious.streambox.domain.m3u.ImportM3uPlaylistUseCase
import com.alicious.streambox.domain.model.MediaServerKind
import com.alicious.streambox.domain.model.Playlist
import com.alicious.streambox.domain.model.SourceType
import com.alicious.streambox.domain.xtream.ImportXtreamPlaylistUseCase
import com.alicious.streambox.fakes.FakePlaylistRepository
import com.alicious.streambox.fakes.FakeSettingsRepository
import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngineBase
import io.ktor.client.engine.HttpClientEngineCapability
import io.ktor.client.engine.HttpClientEngineConfig
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.utils.io.InternalAPI
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RefreshAllPlaylistsUseCaseTest {

    private var networkCalls = 0

    private val engine = object : HttpClientEngineBase("counting") {
        override val config = HttpClientEngineConfig()
        override val dispatcher: CoroutineDispatcher = Dispatchers.Unconfined
        override val supportedCapabilities: Set<HttpClientEngineCapability<*>> = emptySet()

        @InternalAPI
        override suspend fun execute(data: HttpRequestData): HttpResponseData {
            networkCalls++
            error("no network expected")
        }
    }

    @Test
    fun refreshAllSkipsMediaServers() = runTest {
        val repository = FakePlaylistRepository(
            listOf(
                Playlist(
                    id = "s1",
                    name = "Server",
                    sourceType = SourceType.MEDIA_SERVER,
                    mediaServerKind = MediaServerKind.JELLYFIN,
                    mediaServerUrl = "http://127.0.0.1:8096",
                    createdAt = 0,
                    updatedAt = 0,
                ),
            ),
        )
        val client = HttpClient(engine)
        val useCase = RefreshAllPlaylistsUseCase(
            repository,
            ImportM3uPlaylistUseCase(client, repository, FakeSettingsRepository()),
            ImportXtreamPlaylistUseCase(XtreamApi(client), repository),
        )

        val result = useCase()

        assertEquals(0, networkCalls)
        assertTrue(result is RefreshAllResult.Empty || result is RefreshAllResult.Success)
    }
}
