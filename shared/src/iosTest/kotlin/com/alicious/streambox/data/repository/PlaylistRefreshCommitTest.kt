package com.alicious.streambox.data.repository

import com.alicious.streambox.data.local.quietInMemoryDriver
import com.alicious.streambox.db.StreamBoxDatabase
import com.alicious.streambox.domain.model.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class PlaylistRefreshCommitTest {
    private val db = StreamBoxDatabase(quietInMemoryDriver(StreamBoxDatabase.Schema))
    private val repository = SqlDelightPlaylistRepository(db)
    private val playlist = Playlist("p", "Saved", SourceType.M3U, m3uUrl = "https://media.test/list.m3u", createdAt = 0, updatedAt = 0)
    private val channel = Channel("c", "p", name = "Saved channel", streamUrl = "https://media.test/live")

    @Test fun removedSourceIsNeverRecreatedByLateRefresh() = runTest {
        repository.upsertPlaylist(playlist)
        repository.deletePlaylist("p")
        assertFalse(repository.replaceExistingPlaylistContent(playlist, emptyList(), listOf(channel)))
        assertNull(repository.getPlaylist("p"))
        assertTrue(repository.observeChannels("p").first().isEmpty())
    }
    @Test fun refreshCommitsMetadataAndChannelsWithFavoritesPreserved() = runTest {
        repository.upsertPlaylist(playlist)
        repository.replacePlaylistContent("p", emptyList(), listOf(channel))
        repository.setFavorite("c", true)
        assertTrue(repository.replaceExistingPlaylistContent(playlist.copy(updatedAt = 42), emptyList(), listOf(channel.copy(name = "New name"))))
        assertEquals(42L, repository.getPlaylist("p")!!.updatedAt)
        assertTrue(repository.getChannel("c")!!.isFavorite)
        assertEquals("New name", repository.getChannel("c")!!.name)
    }
    @Test fun failedContentCommitRollsBackMetadataAndOldChannels() = runTest {
        repository.upsertPlaylist(playlist)
        repository.replacePlaylistContent("p", emptyList(), listOf(channel))
        assertFails { repository.replaceExistingPlaylistContent(playlist.copy(updatedAt = 99), emptyList(), listOf(channel, channel)) }
        assertEquals(0L, repository.getPlaylist("p")!!.updatedAt)
        assertEquals(listOf(channel), repository.observeChannels("p").first())
    }
    @Test fun refreshPreferenceSurvivesRepositoryRecreation() = runTest {
        val settings = SqlDelightSettingsRepository(db)
        assertFalse(settings.getRefreshOnOpen())
        settings.setRefreshOnOpen(true)
        assertTrue(SqlDelightSettingsRepository(db).getRefreshOnOpen())
        settings.setRefreshOnOpen(false)
        assertFalse(SqlDelightSettingsRepository(db).getRefreshOnOpen())
    }
}
