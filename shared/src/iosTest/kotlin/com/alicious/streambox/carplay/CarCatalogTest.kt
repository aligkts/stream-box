package com.alicious.streambox.carplay

import com.alicious.streambox.domain.model.Category
import com.alicious.streambox.domain.model.Channel
import com.alicious.streambox.domain.model.Playlist
import com.alicious.streambox.domain.model.SourceType
import com.alicious.streambox.fakes.FakePlaylistRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

@OptIn(ExperimentalCoroutinesApi::class)
class CarCatalogTest {

    private fun channel(id: String, categoryId: String?, favorite: Boolean = false) = Channel(
        id = id, playlistId = "p1", categoryId = categoryId, name = id,
        streamUrl = "https://example.test/$id.m3u8", isFavorite = favorite,
    )

    private val repository = FakePlaylistRepository(
        playlists = listOf(Playlist(id = "p1", name = "List", sourceType = SourceType.M3U, createdAt = 0, updatedAt = 0)),
        categories = listOf(
            Category(id = "news", playlistId = "p1", name = "News", sortOrder = 0),
            Category(id = "sport", playlistId = "p1", name = "Sport", sortOrder = 1),
        ),
        channels = listOf(
            channel("n1", "news"), channel("n2", "news"),
            channel("s1", "sport"),
            channel("loose", null),
        ),
    )

    private val hidden = MutableStateFlow<Set<String>>(emptySet())

    private fun TestScope.catalog() = CarCatalog(
        repository = repository,
        scope = CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler)),
        hiddenIds = hidden,
    )

    @Test
    fun hiddenChannelsLeaveListsAndCounts() = runTest {
        var categories: List<CarCategory>? = null
        var news: List<Channel>? = null
        catalog().observeCategories("p1", otherLabel = "Other") { categories = it }
        catalog().observeChannels("p1", "news") { news = it }
        hidden.value = setOf("n1", "s1")
        assertEquals(listOf(CarCategory("news", "News", 1), CarCategory(null, "Other", 1)), categories)
        assertEquals(listOf("n2"), news?.map { it.id })
    }

    @Test
    fun categories_reportChannelCounts() = runTest {
        var latest: List<CarCategory>? = null
        catalog().observeCategories("p1", otherLabel = "Other") { latest = it }
        assertEquals(
            listOf(CarCategory("news", "News", 2), CarCategory("sport", "Sport", 1), CarCategory(null, "Other", 1)),
            latest,
        )
    }

    @Test
    fun categories_includeOtherOnlyWhenUncategorizedChannelsExist() = runTest {
        repository.channels.value = repository.channels.value.filterNot { it.id == "loose" }
        var latest: List<CarCategory>? = null
        catalog().observeCategories("p1", otherLabel = "Other") { latest = it }
        assertEquals(listOf("news", "sport"), assertNotNull(latest).map { it.id })
    }

    @Test
    fun categories_channelPointingAtMissingCategory_countsAsOther() = runTest {
        repository.channels.value = repository.channels.value + channel("orphan", "deleted-category")
        var latest: List<CarCategory>? = null
        catalog().observeCategories("p1", otherLabel = "Other") { latest = it }
        assertEquals(CarCategory(null, "Other", 2), assertNotNull(latest).last())
    }

    @Test
    fun observeChannels_nullCategory_returnsOnlyUncategorized() = runTest {
        repository.channels.value = repository.channels.value + channel("orphan", "deleted-category")
        var latest: List<Channel>? = null
        catalog().observeChannels("p1", categoryId = null) { latest = it }
        assertEquals(listOf("loose", "orphan"), assertNotNull(latest).map { it.id })
    }

    @Test
    fun observeChannels_category_returnsItsChannels() = runTest {
        var latest: List<Channel>? = null
        catalog().observeChannels("p1", categoryId = "news") { latest = it }
        assertEquals(listOf("n1", "n2"), assertNotNull(latest).map { it.id })
    }

    @Test
    fun observeFavorites_updatesWhenFavoriteToggled() = runTest {
        val emissions = mutableListOf<List<String>>()
        catalog().observeFavorites { list -> emissions += list.map { it.id } }
        repository.setFavorite("s1", true)
        assertEquals(listOf(emptyList(), listOf("s1")), emissions)
    }

    @Test
    fun cancel_stopsFurtherCallbacks() = runTest {
        var calls = 0
        val subscription = catalog().observeFavorites { calls++ }
        subscription.cancel()
        repository.setFavorite("s1", true)
        assertEquals(1, calls)
    }

    @Test
    fun librarySourcesListServersAndXtream() = runTest {
        fun playlist(id: String, name: String, type: SourceType) =
            Playlist(id = id, name = name, sourceType = type, createdAt = 0, updatedAt = 0)
        repository.playlists.value = listOf(
            playlist("p1", "List", SourceType.M3U),
            playlist("x1", "panel", SourceType.XTREAM),
            playlist("s1", "Den", SourceType.MEDIA_SERVER),
            playlist("x2", "Attic", SourceType.XTREAM),
        )
        var sources: List<Playlist>? = null
        var channelSources: List<Playlist>? = null
        catalog().observeLibrarySources { sources = it }
        catalog().observePlaylists { channelSources = it }
        assertEquals(listOf("x2", "s1", "x1"), sources?.map { it.id })
        // Xtream sources keep their live channels in the Channels tab too.
        assertEquals(setOf("p1", "x1", "x2"), channelSources?.map { it.id }?.toSet())

        repository.deletePlaylist("s1")
        assertEquals(listOf("x2", "x1"), sources?.map { it.id })
    }
}
