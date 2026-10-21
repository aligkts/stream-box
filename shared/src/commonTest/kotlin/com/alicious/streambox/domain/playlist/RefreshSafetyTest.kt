package com.alicious.streambox.domain.playlist

import com.alicious.streambox.data.xtream.XtreamApi
import com.alicious.streambox.domain.m3u.ImportM3uPlaylistUseCase
import com.alicious.streambox.domain.model.*
import com.alicious.streambox.domain.xtream.ImportXtreamPlaylistUseCase
import com.alicious.streambox.fakes.*
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.respond
import io.ktor.http.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class RefreshSafetyTest {
    private val playlist = Playlist("p", "Saved", SourceType.M3U, m3uUrl = "https://media.test/list.m3u", createdAt = 0, updatedAt = 0)
    private val body = "#EXTM3U\n#EXTINF:-1,Channel\nhttps://media.test/live\n"
    private fun useCase(client: HttpClient, repository: FakePlaylistRepository) = RefreshAllPlaylistsUseCase(repository,
        ImportM3uPlaylistUseCase(client, repository, FakeSettingsRepository()), ImportXtreamPlaylistUseCase(XtreamApi(client), repository))

    @Test fun overlappingRefreshIsBusyAndLateFetchCannotResurrectDeletedPlaylist() = runTest {
        val repository = FakePlaylistRepository(listOf(playlist))
        val entered = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
        var requests = 0
        val client = HttpClient(mockEngineOn(StandardTestDispatcher(testScheduler)) {
            requests++; entered.complete(Unit); release.await()
            respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "audio/x-mpegurl"))
        })
        val refresh = useCase(client, repository)
        val running = async { refresh() }; entered.await()
        assertEquals(RefreshAllResult.Busy, refresh())
        repository.deletePlaylist("p"); release.complete(Unit)
        assertIs<RefreshAllResult.PartialFailure>(running.await())
        assertNull(repository.getPlaylist("p"))
        assertTrue(repository.channels.value.isEmpty())
        assertEquals(1, requests)
        client.close()
    }
    @Test fun cancellationEscapesImporterAndReleasesSingleFlight() = runTest {
        val repository = FakePlaylistRepository(listOf(playlist))
        val entered = CompletableDeferred<Unit>()
        var pause = true
        val client = HttpClient(mockEngineOn(StandardTestDispatcher(testScheduler)) {
            if (pause) { entered.complete(Unit); awaitCancellation() }
            respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "audio/x-mpegurl"))
        })
        val refresh = useCase(client, repository)
        val job = async { refresh() }; entered.await(); job.cancelAndJoin()
        assertTrue(job.isCancelled)
        assertNotNull(repository.getPlaylist("p"))
        pause = false
        assertIs<RefreshAllResult.Success>(refresh())
        client.close()
    }
    @Test fun failedFetchLeavesSavedChannelsAndFavoritesIntact() = runTest {
        val channel = Channel("c", "p", name = "Keep", streamUrl = "https://media.test/keep", isFavorite = true)
        val repository = FakePlaylistRepository(playlists = listOf(playlist), channels = listOf(channel))
        val client = HttpClient(mockEngineOn(StandardTestDispatcher(testScheduler)) { respond("", HttpStatusCode.ServiceUnavailable) })
        assertIs<RefreshAllResult.PartialFailure>(useCase(client, repository)())
        assertEquals(listOf(channel), repository.channels.value)
        client.close()
    }
}
