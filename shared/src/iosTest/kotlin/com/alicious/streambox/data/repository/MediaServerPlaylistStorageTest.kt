package com.alicious.streambox.data.repository

import app.cash.sqldelight.driver.native.inMemoryDriver
import com.alicious.streambox.db.StreamBoxDatabase
import com.alicious.streambox.domain.model.MediaServerKind
import com.alicious.streambox.domain.model.Playlist
import com.alicious.streambox.domain.model.SourceType
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MediaServerPlaylistStorageTest {

    private val repository = SqlDelightPlaylistRepository(
        database = StreamBoxDatabase(inMemoryDriver(StreamBoxDatabase.Schema)),
    )

    private fun server() = Playlist(
        id = "s1",
        name = "Home server",
        sourceType = SourceType.MEDIA_SERVER,
        mediaServerKind = MediaServerKind.EMBY,
        mediaServerUrl = "http://192.168.1.5:8096",
        mediaServerUserId = "user-1",
        mediaServerUserName = "demo",
        createdAt = 1,
        updatedAt = 2,
    )

    @Test
    fun roundTrip() = runTest {
        repository.upsertPlaylist(server())

        val loaded = repository.getPlaylist("s1")!!
        assertEquals(SourceType.MEDIA_SERVER, loaded.sourceType)
        assertEquals(MediaServerKind.EMBY, loaded.mediaServerKind)
        assertEquals("http://192.168.1.5:8096", loaded.mediaServerUrl)
        assertEquals("user-1", loaded.mediaServerUserId)
        assertEquals("demo", loaded.mediaServerUserName)
        assertNull(loaded.xtreamPassword)
    }

    @Test
    fun updateKeepsMediaServerFields() = runTest {
        repository.upsertPlaylist(server())
        repository.upsertPlaylist(server().copy(name = "Renamed", mediaServerKind = MediaServerKind.JELLYFIN))

        val loaded = repository.getPlaylist("s1")!!
        assertEquals("Renamed", loaded.name)
        assertEquals(MediaServerKind.JELLYFIN, loaded.mediaServerKind)
        assertEquals("user-1", loaded.mediaServerUserId)
    }
}
