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

class ChannelHealthRepositoryTest {

    private val database = StreamBoxDatabase(inMemoryDriver(StreamBoxDatabase.Schema))
    private val playlists = SqlDelightPlaylistRepository(database)
    private val health = SqlDelightChannelHealthRepository(database)

    private suspend fun seed(playlistId: String, vararg ids: String) {
        playlists.upsertPlaylist(
            Playlist(id = playlistId, name = playlistId, sourceType = SourceType.M3U, createdAt = 0, updatedAt = 0),
        )
        playlists.replacePlaylistContent(
            playlistId,
            emptyList(),
            ids.map { Channel(id = it, playlistId = playlistId, name = it, streamUrl = "https://example.test/$it") },
        )
    }

    @Test
    fun storesResultsAndReportsUnavailable() = runTest {
        seed("p1", "a", "b")
        health.record(mapOf("a" to true, "b" to false), atMillis = 10)
        assertEquals(setOf("b"), health.observeUnavailableIds().first())
        health.record(mapOf("b" to true), atMillis = 20)
        assertEquals(emptySet(), health.observeUnavailableIds().first())
    }

    @Test
    fun checkedSinceIsPerPlaylist() = runTest {
        seed("p1", "a", "b")
        seed("p2", "c")
        health.record(mapOf("a" to true, "c" to true), atMillis = 10)
        health.record(mapOf("b" to false), atMillis = 30)
        assertEquals(setOf("b"), health.checkedSince("p1", sinceMillis = 20))
        assertEquals(setOf("c"), health.checkedSince("p2", sinceMillis = 0))
    }

    @Test
    fun rowsGoAwayWithTheirPlaylist() = runTest {
        seed("p1", "a")
        health.record(mapOf("a" to false), atMillis = 10)
        playlists.deletePlaylist("p1")
        assertEquals(emptySet(), health.observeUnavailableIds().first())
    }
}
