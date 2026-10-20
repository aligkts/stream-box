package com.alicious.streambox.presentation.screens.library

import com.alicious.streambox.data.mediaserver.MediaServerError
import com.alicious.streambox.domain.library.LibraryRoot
import com.alicious.streambox.domain.library.LibrarySource
import com.alicious.streambox.domain.library.LibrarySources
import com.alicious.streambox.domain.library.XtreamResumeReporter
import com.alicious.streambox.domain.mediaserver.MediaNode
import com.alicious.streambox.domain.mediaserver.MediaNodeKind
import com.alicious.streambox.domain.mediaserver.MediaPage
import com.alicious.streambox.domain.mediaserver.orderForPlayback
import com.alicious.streambox.domain.repository.XtreamResumeRepository
import com.alicious.streambox.domain.repository.XtreamResumeRow
import com.alicious.streambox.fakes.FakePlaylistRepository
import com.alicious.streambox.fakes.FakeSettingsRepository
import com.alicious.streambox.fakes.FakeStreamPlayer
import com.alicious.streambox.fakes.RecordingAnalytics
import com.alicious.streambox.player.PlaybackSession
import com.alicious.streambox.player.ServerEntry
import kotlinx.coroutines.CompletableDeferred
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

/** Phone taps on playable items: which playlist's item plays, and when the player opens. */
@OptIn(ExperimentalCoroutinesApi::class)
class MediaLibraryPlayTest {
    private val testDispatcher = StandardTestDispatcher()
    private val players = mutableListOf<FakeStreamPlayer>()
    private val saved = mutableListOf<String>()

    private val resume = object : XtreamResumeRepository {
        override suspend fun save(playlistId: String, itemId: String, title: String, positionMillis: Long, durationMillis: Long) {
            saved += "$playlistId/$itemId"
        }
        override suspend fun positions(playlistId: String): Map<String, Pair<Long, Long>> = emptyMap()
        override suspend fun continueWatching(playlistId: String, limit: Int): List<XtreamResumeRow> = emptyList()
    }

    private val sources = mapOf("A" to FakeLibrarySource("A"), "B" to FakeLibrarySource("B"))

    @AfterTest fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.scope() = CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler))

    private fun TestScope.session() = PlaybackSession(
        createPlayer = { FakeStreamPlayer().also { players += it } },
        repository = FakePlaylistRepository(),
        settingsRepository = FakeSettingsRepository(),
        analytics = RecordingAnalytics(),
        scope = scope(),
        serverProgress = XtreamResumeReporter(resume, scope()),
    )

    private fun TestScope.model(playlistId: String, session: PlaybackSession): MediaLibraryViewModel {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        return MediaLibraryViewModel(playlistId, LibrarySources { sources[it] }, session).also { advanceUntilIdle() }
    }

    @Test fun sameItemIdFromAnotherPlaylistStartsThatPlaylistsItem() = runTest(testDispatcher) {
        val session = session()
        val a = model("A", session)
        val b = model("B", session)

        assertTrue(a.play(a.ui.value.items.first { it.id == "vod:1" }))
        advanceUntilIdle()
        players.last().play()
        advanceUntilIdle()
        assertEquals("A", session.currentServerPlaylistId)

        assertTrue(b.play(b.ui.value.items.first { it.id == "vod:1" }))
        advanceUntilIdle()
        assertEquals("B", session.currentServerPlaylistId)
        assertEquals(2, players.last().mediaCalls.size)
        assertEquals("http://127.0.0.1:9/B/vod:1.mp4", players.last().mediaCalls.last().first)
        players.last().play()
        advanceUntilIdle()
        assertTrue("B/vod:1" in saved, "B's resume row is written")
    }

    @Test fun twoQuickTapsPlayTheSecondItemAndOpenThePlayerOnce() = runTest(testDispatcher) {
        val session = session()
        val vm = model("A", session)
        val gate = CompletableDeferred<Unit>().also { sources.getValue("A").gates["vod:1"] = it }
        val opened = mutableListOf<String>()

        assertTrue(vm.play(vm.ui.value.items.first { it.id == "vod:1" }) { opened += "vod:1" })
        assertTrue(opened.isEmpty(), "the player opens only once something plays")
        assertTrue(vm.play(vm.ui.value.items.first { it.id == "vod:2" }) { opened += "vod:2" })
        gate.complete(Unit)
        advanceUntilIdle()

        assertEquals("vod:2", session.external.value?.serverItemId)
        assertEquals(listOf("http://127.0.0.1:9/A/vod:2.mp4"), players.flatMap { p -> p.mediaCalls.map { it.first } })
        assertEquals(listOf("vod:2"), opened)
    }

    @Test fun noQueueOpensNoPlayer() = runTest(testDispatcher) {
        val session = session()
        val vm = model("A", session)
        sources.getValue("A").noQueue = true
        val opened = mutableListOf<String>()

        vm.play(vm.ui.value.items.first { it.id == "vod:1" }) { opened += "vod:1" }
        advanceUntilIdle()

        assertNull(session.external.value)
        assertTrue(opened.isEmpty())
    }

    @Test fun adoptingThePlayingItemOpensThePlayerAtOnce() = runTest(testDispatcher) {
        val session = session()
        val vm = model("A", session)
        val node = vm.ui.value.items.first { it.id == "vod:1" }
        vm.play(node)
        advanceUntilIdle()
        players.last().play()
        sources.getValue("A").gates["vod:1"] = CompletableDeferred() // a new queue would never come

        val opened = mutableListOf<String>()
        assertTrue(vm.play(node) { opened += "vod:1" })
        assertEquals(listOf("vod:1"), opened)
        assertEquals(1, players.last().mediaCalls.size)
    }
}

internal fun fakeMovie(id: String) = MediaNode(
    id = id, name = id, kind = MediaNodeKind.MOVIE, playable = true, positionMillis = 0, durationMillis = 600_000,
    seasonNumber = null, episodeNumber = null, seriesName = null,
)

/** Two movies at the root; stream URLs are `http://127.0.0.1:9/<playlist>/<id>.mp4`. A gated item's queue waits; [noQueue] makes every queue null. */
internal class FakeLibrarySource(private val playlistId: String) : LibrarySource {
    val gates = mutableMapOf<String, CompletableDeferred<Unit>>()
    var noQueue = false

    override suspend fun root() = LibraryRoot(emptyList(), listOf(fakeMovie("vod:1"), fakeMovie("vod:2")))
    override suspend fun children(parent: MediaNode, startIndex: Int) = MediaPage(emptyList(), 0)
    override suspend fun queue(nodes: List<MediaNode>, start: MediaNode): Pair<List<ServerEntry>, Int>? {
        gates[start.id]?.await()
        if (noQueue) return null
        val ordered = orderForPlayback(nodes)
        val entries = ordered.map {
            ServerEntry(
                playlistId = playlistId, itemId = it.id, title = it.name, startMillis = 0, durationMillis = 600_000,
                playSessionId = "ps", candidates = listOf("http://127.0.0.1:9/$playlistId/${it.id}.mp4"),
            )
        }
        return entries to ordered.indexOfFirst { it.id == start.id }
    }
    override fun error(e: Throwable) = MediaServerError.FAILED
    override val supportsSignInAgain: Boolean get() = false
    override suspend fun signInAgain(password: String): MediaServerError? = MediaServerError.FAILED
}
