package com.alicious.streambox.presentation.screens.home

import com.alicious.streambox.data.mediaserver.MediaServerApi
import com.alicious.streambox.domain.playlist.StartupPlaylistRefresh
import com.alicious.streambox.domain.playlist.RefreshAllResult
import com.alicious.streambox.domain.mediaserver.MediaServerAccounts
import com.alicious.streambox.domain.model.MediaServerKind
import com.alicious.streambox.domain.model.Playlist
import com.alicious.streambox.domain.model.SourceType
import com.alicious.streambox.fakes.FakePlaylistRepository
import com.alicious.streambox.fakes.FakeSettingsRepository
import com.alicious.streambox.fakes.FakeStreamPlayer
import com.alicious.streambox.fakes.RecordingAnalytics
import com.alicious.streambox.fakes.mockEngineOn
import com.alicious.streambox.platform.InMemorySecretStore
import com.alicious.streambox.platform.mediaServerTokenKey
import com.alicious.streambox.player.PlaybackSession
import com.alicious.streambox.player.PlaybackState
import com.alicious.streambox.player.PlaybackSurface
import com.alicious.streambox.player.ServerEntry
import com.alicious.streambox.player.ServerProgressReporter
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelTest {
    private val testDispatcher = StandardTestDispatcher()
    private val events = mutableListOf<String>()
    private val repository = FakePlaylistRepository(
        playlists = listOf(
            Playlist(
                id = "srv", name = "Den", sourceType = SourceType.MEDIA_SERVER,
                mediaServerKind = MediaServerKind.JELLYFIN, mediaServerUrl = "http://127.0.0.1:8096",
                mediaServerUserId = "u1", mediaServerUserName = "demo", createdAt = 0, updatedAt = 0,
            ),
            Playlist(id = "m3u", name = "TV", sourceType = SourceType.M3U, createdAt = 0, updatedAt = 0),
            Playlist(
                id = "xt", name = "Panel", sourceType = SourceType.XTREAM, xtreamServerUrl = "http://127.0.0.1:9",
                xtreamUsername = "alice", xtreamPassword = "hunter2", createdAt = 0, updatedAt = 0,
            ),
        ),
    )
    private val secrets = InMemorySecretStore().apply { set(mediaServerTokenKey("srv"), "tok") }
    private val api = MediaServerApi(
        HttpClient(
            mockEngineOn(testDispatcher) { request ->
                if (request.url.encodedPath.endsWith("/Sessions/Logout")) events += "logout"
                respond("", HttpStatusCode.NoContent)
            },
        ) { expectSuccess = false },
        appVersion = "1.0",
        deviceName = "Test",
    )
    private val accounts = MediaServerAccounts(api, repository, secrets, FakeSettingsRepository(), clock = { 0L })

    private val reporter = object : ServerProgressReporter {
        override fun started(entry: ServerEntry, positionMillis: Long) = Unit
        override fun progress(entry: ServerEntry, positionMillis: Long, paused: Boolean) = Unit
        override fun stopped(entry: ServerEntry, positionMillis: Long) { events += "stopped:${entry.itemId}" }
    }

    @AfterTest fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.session() = PlaybackSession(
        createPlayer = { FakeStreamPlayer() },
        repository = repository,
        settingsRepository = FakeSettingsRepository(),
        analytics = RecordingAnalytics(),
        scope = CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler)),
        serverProgress = reporter,
    )

    private fun TestScope.model(session: PlaybackSession): HomeViewModel {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        return HomeViewModel(repository, accounts, session, StartupPlaylistRefresh(FakeSettingsRepository(), session.playbackIdle, { RefreshAllResult.Empty }))
    }

    private fun TestScope.playServerItem(session: PlaybackSession, playlistId: String) {
        val entry = ServerEntry(
            playlistId = playlistId, itemId = "e1", title = "One", startMillis = 0, durationMillis = 600_000,
            playSessionId = "ps1", candidates = listOf("http://127.0.0.1:8096/Videos/e1/stream?static=true&ApiKey=tok"),
        )
        session.playServerItem(listOf(entry), 0, PlaybackSurface.PHONE)
        session.player.play()
        advanceUntilIdle()
        assertEquals("e1", session.external.value?.serverItemId)
    }

    private fun playlist(id: String) = repository.playlists.value.first { it.id == id }

    @Test fun deletingTheServerThatPlaysStopsPlaybackBeforeLogout() = runTest(testDispatcher) {
        val session = session()
        val vm = model(session)
        playServerItem(session, "srv")
        assertEquals("srv", session.currentServerPlaylistId)

        vm.requestDelete(playlist("srv"))
        vm.confirmDelete()
        advanceUntilIdle()

        assertEquals(PlaybackState.Idle, session.state.value)
        assertNull(session.external.value)
        assertNull(session.currentServerPlaylistId)
        assertEquals(listOf("stopped:e1", "logout"), events)
        assertNull(repository.getPlaylist("srv"))
        assertNull(secrets.get(mediaServerTokenKey("srv")))
    }

    @Test fun deletingTheXtreamSourceThatPlaysStopsPlayback() = runTest(testDispatcher) {
        val session = session()
        val vm = model(session)
        playServerItem(session, "xt")
        assertEquals("xt", session.currentServerPlaylistId)

        vm.requestDelete(playlist("xt"))
        vm.confirmDelete()
        advanceUntilIdle()

        assertEquals(PlaybackState.Idle, session.state.value)
        assertNull(session.external.value)
        assertNull(session.currentServerPlaylistId)
        assertEquals(listOf("stopped:e1"), events) // no logout: Xtream has no server session
        assertNull(repository.getPlaylist("xt"))
    }

    @Test fun deletingAnotherXtreamSourceKeepsPlayback() = runTest(testDispatcher) {
        val session = session()
        val vm = model(session)
        playServerItem(session, "srv")

        vm.requestDelete(playlist("xt"))
        vm.confirmDelete()
        advanceUntilIdle()

        assertEquals("srv", session.currentServerPlaylistId)
        assertEquals("e1", session.external.value?.serverItemId)
        assertNull(repository.getPlaylist("xt"))
    }

    @Test fun mediaServerDeleteGoesThroughRemove() = runTest(testDispatcher) {
        val session = session()
        val vm = model(session)

        vm.requestDelete(playlist("srv"))
        vm.confirmDelete()
        advanceUntilIdle()

        assertEquals(listOf("logout"), events) // logged out on the server, nothing was playing
        assertNull(secrets.get(mediaServerTokenKey("srv")))
        assertNull(repository.getPlaylist("srv"))
        assertNull(vm.pendingDelete.value)
    }

    @Test fun deletingAnotherSourceLeavesServerPlaybackAlone() = runTest(testDispatcher) {
        val session = session()
        val vm = model(session)
        playServerItem(session, "srv")

        vm.requestDelete(playlist("m3u"))
        vm.confirmDelete()
        advanceUntilIdle()

        assertEquals("e1", session.external.value?.serverItemId)
        assertTrue(events.isEmpty()) // no stop report, no logout
        assertNull(repository.getPlaylist("m3u"))
        assertEquals("tok", secrets.get(mediaServerTokenKey("srv")))
    }

    @Test fun doubleConfirmRemovesOnce() = runTest(testDispatcher) {
        val session = session()
        val vm = model(session)

        vm.requestDelete(playlist("srv"))
        vm.confirmDelete()
        vm.confirmDelete() // a second tap while the first removal is still logging out
        assertNull(vm.pendingDelete.value)
        advanceUntilIdle()

        assertEquals(listOf("logout"), events)
        assertNull(repository.getPlaylist("srv"))
    }
}
