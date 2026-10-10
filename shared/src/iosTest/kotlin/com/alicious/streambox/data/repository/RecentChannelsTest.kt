package com.alicious.streambox.data.repository

import app.cash.sqldelight.driver.native.inMemoryDriver
import com.alicious.streambox.db.StreamBoxDatabase
import com.alicious.streambox.domain.model.Channel
import com.alicious.streambox.domain.model.Playlist
import com.alicious.streambox.domain.model.SourceType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RecentChannelsTest {

    private var clock = 1_000L
    private val repository = SqlDelightPlaylistRepository(
        database = StreamBoxDatabase(inMemoryDriver(StreamBoxDatabase.Schema)),
        now = { clock++ },
    )

    private fun playlist(id: String) = Playlist(
        id = id,
        name = id,
        sourceType = SourceType.M3U,
        m3uUrl = "https://example.test/$id.m3u",
        createdAt = 0,
        updatedAt = 0,
    )

    private fun channel(id: String, playlistId: String = "p1") = Channel(
        id = id,
        playlistId = playlistId,
        name = id,
        streamUrl = "https://example.test/$id.m3u8",
    )

    private suspend fun seed(playlistId: String, vararg channelIds: String) {
        repository.upsertPlaylist(playlist(playlistId))
        repository.replacePlaylistContent(
            playlistId = playlistId,
            categories = emptyList(),
            channels = channelIds.map { channel(it, playlistId) },
        )
    }

    private suspend fun recentIds() = repository.observeRecents().first().map { it.id }

    @Test
    fun markWatched_listsNewestFirst() = runTest {
        seed("p1", "a", "b")
        repository.markWatched("a")
        repository.markWatched("b")
        assertEquals(listOf("b", "a"), recentIds())
    }

    @Test
    fun markWatched_sameChannelTwice_keepsOneRow() = runTest {
        seed("p1", "a", "b")
        repository.markWatched("a")
        repository.markWatched("b")
        repository.markWatched("a")
        assertEquals(listOf("a", "b"), recentIds())
    }

    @Test
    fun markWatched_capsAtFifty() = runTest {
        val ids = (1..51).map { "c$it" }
        seed("p1", *ids.toTypedArray())
        ids.forEach { repository.markWatched(it) }
        val recents = recentIds()
        assertEquals(50, recents.size)
        assertFalse("c1" in recents)
        assertEquals("c51", recents.first())
    }

    @Test
    fun deletePlaylist_removesItsRecents() = runTest {
        seed("p1", "a")
        seed("p2", "z")
        repository.markWatched("a")
        repository.markWatched("z")
        repository.deletePlaylist("p1")
        assertEquals(listOf("z"), recentIds())
    }

    @Test
    fun replacePlaylistContent_dropsRecentsForRemovedChannels() = runTest {
        seed("p1", "a", "b")
        repository.markWatched("a")
        repository.replacePlaylistContent("p1", emptyList(), listOf(channel("b")))
        assertTrue(recentIds().isEmpty())
    }

    @Test
    fun markWatched_unknownChannel_isIgnored() = runTest {
        seed("p1", "a")
        repository.markWatched("missing")
        assertTrue(recentIds().isEmpty())
    }
}
