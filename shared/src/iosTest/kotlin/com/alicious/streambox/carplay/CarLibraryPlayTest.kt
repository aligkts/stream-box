package com.alicious.streambox.carplay

import com.alicious.streambox.domain.library.LibrarySources
import com.alicious.streambox.domain.mediaserver.MediaNode
import com.alicious.streambox.fakes.FakePlaylistRepository
import com.alicious.streambox.fakes.FakeSettingsRepository
import com.alicious.streambox.fakes.FakeStreamPlayer
import com.alicious.streambox.fakes.RecordingAnalytics
import com.alicious.streambox.player.PlaybackSession
import com.alicious.streambox.presentation.screens.library.FakeLibrarySource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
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

    @Test fun twoQuickTapsPlayTheSecondItemAndShowThePlayerOnce() = runTest(testDispatcher) {
        val f = fixture()
        val a = items(f.library, "A")
        val gate = CompletableDeferred<Unit>().also { sources.getValue("A").gates["vod:1"] = it }
        val shown = mutableListOf<String>()

        assertTrue(f.library.play("A", a, a.first { it.id == "vod:1" }) { shown += "vod:1" })
        assertTrue(shown.isEmpty(), "the player shows only once something plays")
        assertTrue(f.library.play("A", a, a.first { it.id == "vod:2" }) { shown += "vod:2" })
        gate.complete(Unit)
        advanceUntilIdle()

        assertEquals("vod:2", f.session.external.value?.serverItemId)
        assertEquals(listOf("http://127.0.0.1:9/A/vod:2.mp4"), players.flatMap { p -> p.mediaCalls.map { it.first } })
        assertEquals(listOf("vod:2"), shown)
    }

    @Test fun noQueueShowsNoPlayer() = runTest(testDispatcher) {
        val f = fixture()
        val a = items(f.library, "A")
        sources.getValue("A").noQueue = true
        val shown = mutableListOf<String>()

        f.library.play("A", a, a.first { it.id == "vod:1" }) { shown += "vod:1" }
        advanceUntilIdle()

        assertNull(f.session.external.value)
        assertTrue(shown.isEmpty())
    }

    @Test fun adoptingThePlayingItemShowsThePlayerAtOnce() = runTest(testDispatcher) {
        val f = fixture()
        val a = items(f.library, "A")
        f.library.play("A", a, a.first { it.id == "vod:1" })
        advanceUntilIdle()
        players.last().play()

        val shown = mutableListOf<String>()
        assertTrue(f.library.play("A", a, a.first { it.id == "vod:1" }) { shown += "vod:1" })
        assertEquals(listOf("vod:1"), shown)
        assertEquals(1, players.last().mediaCalls.size)
    }
}
