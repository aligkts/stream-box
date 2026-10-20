package com.alicious.streambox.domain.search

import app.cash.sqldelight.driver.native.inMemoryDriver
import com.alicious.streambox.data.repository.SqlDelightPlaylistRepository
import com.alicious.streambox.db.StreamBoxDatabase
import com.alicious.streambox.domain.model.Channel
import com.alicious.streambox.domain.model.LocalVideo
import com.alicious.streambox.domain.model.Playlist
import com.alicious.streambox.domain.model.SourceType
import com.alicious.streambox.fakes.FakeLocalVideoRepository
import com.alicious.streambox.fakes.FakeSettingsRepository
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SearchCatalogTest {
    private val database = StreamBoxDatabase(inMemoryDriver(StreamBoxDatabase.Schema))
    private val repository = SqlDelightPlaylistRepository(database)
    private val videos = FakeLocalVideoRepository()
    private val settings = FakeSettingsRepository()
    private val catalog = SearchCatalog(repository, videos, settings)

    private fun channel(id: String, name: String, playlistId: String = "p1", favorite: Boolean = false) =
        Channel(
            id = id, playlistId = playlistId, name = name,
            streamUrl = "https://example.test/$id.m3u8", isFavorite = favorite,
        )

    private suspend fun seed(playlistId: String, playlistName: String, vararg channels: Channel) {
        repository.upsertPlaylist(
            Playlist(id = playlistId, name = playlistName, sourceType = SourceType.M3U, createdAt = 0, updatedAt = 0),
        )
        repository.replacePlaylistContent(playlistId, emptyList(), channels.toList(), preserveFavorites = false)
    }

    private fun video(id: String, title: String) = LocalVideo(
        id = id, title = title, fileName = "$id.mov", durationMillis = 0, positionMillis = 0, sizeBytes = 0, addedAt = 0,
    )

    @Test fun matchesAcrossPlaylists() = runTest {
        seed("p1", "Home list", channel("a", "Sky Sports HD", "p1"), channel("b", "News 24", "p1"))
        seed("p2", "Travel list", channel("c", "BeIN SPORTS 1", "p2"))

        val hits = catalog.search("sports", channelLimit = 200).channels

        assertEquals(setOf("a" to "Home list", "c" to "Travel list"), hits.map { it.channel.id to it.playlistName }.toSet())
    }

    @Test fun allTokensMustMatch() = runTest {
        seed("p1", "List", channel("a", "Sky Sports HD"), channel("b", "Sky News"))

        val hits = catalog.search("sky sports", channelLimit = 200).channels

        assertEquals(listOf("a"), hits.map { it.channel.id })
    }

    @Test fun prefixThenFavoriteOrder() = runTest {
        seed(
            "p1", "List",
            channel("a", "A Sports"),
            channel("best", "Best Sports", favorite = true),
            channel("one", "Sports One"),
            channel("zero", "Sports Zero", favorite = true),
        )

        val hits = catalog.search("sports", channelLimit = 200).channels

        assertEquals(listOf("zero", "one", "best", "a"), hits.map { it.channel.id })
    }

    @Test fun minimumTwoChars() = runTest {
        seed("p1", "List", channel("a", "A Sports"))
        videos.videos.value = listOf(video("v", "A clip"))

        val results = catalog.search("a", channelLimit = 200)

        assertTrue(results.channels.isEmpty())
        assertTrue(results.videos.isEmpty())
        // Punctuation only normalizes to nothing.
        assertTrue(catalog.search(" -!- ", channelLimit = 200).channels.isEmpty())
    }

    @Test fun shortTokensAreDropped() = runTest {
        seed("p1", "List", channel("a", "Sky Sports"), channel("b", "A B C"))
        videos.videos.value = listOf(video("v", "A B clip"))

        val none = catalog.search("a b", channelLimit = 200)
        assertTrue(none.channels.isEmpty())
        assertTrue(none.videos.isEmpty())
        // A one-letter token does not narrow the match.
        assertEquals(listOf("a"), catalog.search("sky s", channelLimit = 200).channels.map { it.channel.id })
        assertEquals(listOf("v"), catalog.search("clip x", channelLimit = 200).videos.map { it.id })
    }

    @Test fun respectsLimit() = runTest {
        seed("p1", "List", *(1..30).map { channel("c$it", "Sports $it") }.toTypedArray())

        assertEquals(10, catalog.search("sports", channelLimit = 10).channels.size)
        assertEquals(30, catalog.search("sports", channelLimit = 200).channels.size)
    }

    @Test fun hidesUnavailableWhenSettingOn() = runTest {
        seed("p1", "List", channel("a", "Sports A"), channel("b", "Sports B"), channel("c", "Sports C"))
        database.channelHealthQueries.upsert("a", 0, 1)
        database.channelHealthQueries.upsert("b", 1, 1)

        settings.hideUnavailable.value = true
        // The limit still fills after hidden rows are dropped.
        assertEquals(listOf("b", "c"), catalog.search("sports", channelLimit = 2).channels.map { it.channel.id })

        settings.hideUnavailable.value = false
        assertEquals(listOf("a", "b", "c"), catalog.search("sports", channelLimit = 200).channels.map { it.channel.id })
    }

    @Test fun matchesOwnVideoTitles() = runTest {
        videos.videos.value = listOf(video("v1", "Café Holiday"), video("v2", "Birthday"), video("v3", "Holiday cafe 2"))

        val found = catalog.search("CAFE holiday", channelLimit = 200).videos

        assertEquals(listOf("v1", "v3"), found.map { it.id })
    }

    @Test fun wildcardsAreLiteral() = runTest {
        seed("p1", "List", channel("a", "Sports 100%"), channel("b", "my_channel"))

        assertTrue(catalog.search("%", channelLimit = 200).channels.isEmpty())
        assertTrue(catalog.search("_", channelLimit = 200).channels.isEmpty())
        assertTrue(catalog.search("%%", channelLimit = 200).channels.isEmpty())
        assertTrue(catalog.search("__", channelLimit = 200).channels.isEmpty())
        assertTrue(catalog.search("''", channelLimit = 200).channels.isEmpty())
        // The rest of a name around a wildcard still matches as text.
        assertEquals(listOf("b"), catalog.search("my_chan", channelLimit = 200).channels.map { it.channel.id })
    }

    @Test fun reimportFillsSearchName() = runTest {
        seed("p1", "List", channel("a", "Télé Café"))
        assertEquals("tele cafe", database.channelQueries.selectById("a").executeAsOne().search_name)

        seed("p1", "List", channel("a", "SKY-Sports  HD"))
        assertEquals("sky sports hd", database.channelQueries.selectById("a").executeAsOne().search_name)
        assertEquals(listOf("a"), catalog.search("sky sports", channelLimit = 200).channels.map { it.channel.id })
    }
}
