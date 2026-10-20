package com.alicious.streambox.carplay

import com.alicious.streambox.domain.library.LibrarySources
import com.alicious.streambox.domain.mediaserver.MediaNode
import com.alicious.streambox.fakes.FakePlaylistRepository
import com.alicious.streambox.fakes.FakeSettingsRepository
import com.alicious.streambox.fakes.FakeStreamPlayer
import com.alicious.streambox.fakes.RecordingAnalytics
import com.alicious.streambox.player.PlaybackSession
import com.alicious.streambox.presentation.screens.library.FakeLibrarySource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Car taps on playable items: which playlist's item plays, and when the car shows its player. */
@OptIn(ExperimentalCoroutinesApi::class)
class CarLibraryPlayTest {
    private val testDispatcher = StandardTestDispatcher()
    private val players = mutableListOf<FakeStreamPlayer>()
    private val sources = mapOf("A" to FakeLibrarySource("A"), "B" to FakeLibrarySource("B"))

    private class Fixture(val library: CarLibrary, val session: PlaybackSession)

    private fun TestScope.fixture(): Fixture {
        val scope = CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler))
        val session = PlaybackSession(
            createPlayer = { FakeStreamPlayer().also { players += it } },
            repository = FakePlaylistRepository(),
            settingsRepository = FakeSettingsRepository(),
            analytics = RecordingAnalytics(),
            scope = scope,
        )
        return Fixture(CarLibrary(LibrarySources { sources[it] }, session, scope), session)
    }

    private fun TestScope.items(library: CarLibrary, playlistId: String, parent: MediaNode? = null): List<MediaNode> {
        val results = mutableListOf<CarLibraryResult>()
        library.load(playlistId, parent) { results += it }
        advanceUntilIdle()
        return results.single().items
    }

    @Test fun sameItemIdFromAnotherPlaylistStartsThatPlaylistsItem() = runTest(testDispatcher) {
        val f = fixture()
        val a = items(f.library, "A")
        val b = items(f.library, "B")
        assertTrue(f.library.play("A", a, a.first { it.id == "vod:1" }))
        advanceUntilIdle()
        players.last().play()
        assertEquals("A", f.session.currentServerPlaylistId)

        assertTrue(f.library.play("B", b, b.first { it.id == "vod:1" }))
        advanceUntilIdle()
        assertEquals("B", f.session.currentServerPlaylistId)
        assertEquals("http://127.0.0.1:9/B/vod:1.mp4", players.last().mediaCalls.last().first)
    }
}
