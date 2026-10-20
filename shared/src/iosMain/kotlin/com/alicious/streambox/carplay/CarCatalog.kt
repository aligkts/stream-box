package com.alicious.streambox.carplay

import com.alicious.streambox.domain.model.Category
import com.alicious.streambox.domain.model.Channel
import com.alicious.streambox.domain.model.LocalVideo
import com.alicious.streambox.domain.model.Playlist
import com.alicious.streambox.domain.model.SourceType
import com.alicious.streambox.domain.repository.LocalVideoRepository
import com.alicious.streambox.domain.repository.PlaylistRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

fun interface Cancellable {
    fun cancel()
}

/** A browsable group on the car display. [id] is null for channels that belong to no category. */
data class CarCategory(
    val id: String?,
    val name: String,
    val channelCount: Int,
)

/**
 * Callback-based view of the playlist data for the Swift CarPlay layer, which cannot
 * collect Kotlin Flows directly. Callbacks run on [scope]'s dispatcher (main in production).
 */
class CarCatalog(
    private val repository: PlaylistRepository,
    private val scope: CoroutineScope,
    /** Channels to leave out of playlist browsing (they failed the background check). */
    private val hiddenIds: Flow<Set<String>> = flowOf(emptySet()),
    private val localVideos: LocalVideoRepository? = null,
) {
    /** Channel sources (Xtream included, for its live channels); media servers are listed by [observeLibrarySources]. */
    fun observePlaylists(onChange: (List<Playlist>) -> Unit): Cancellable =
        repository.observePlaylists()
            .map { list -> list.filter { it.sourceType != SourceType.MEDIA_SERVER } }
            .subscribe(onChange)

    /** The car's Library tab: media servers and Xtream sources (their movies and series), by name. */
    fun observeLibrarySources(onChange: (List<Playlist>) -> Unit): Cancellable =
        repository.observePlaylists()
            .map { list ->
                list.filter { it.sourceType == SourceType.MEDIA_SERVER || it.sourceType == SourceType.XTREAM }
                    .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
            }
            .subscribe(onChange)

    fun observeCategories(
        playlistId: String,
        otherLabel: String,
        onChange: (List<CarCategory>) -> Unit,
    ): Cancellable =
        combine(
            repository.observeCategories(playlistId),
            repository.observeChannels(playlistId),
            hiddenIds,
        ) { categories, channels, hidden ->
            val known = categories.map { it.id }.toSet()
            val group = { channel: Channel -> channel.categoryId.takeIf { id -> id in known } }
            val all = channels.groupingBy(group).eachCount()
            val visible = channels.filter { it.id !in hidden }.groupingBy(group).eachCount()
            buildList {
                categories.forEach { category ->
                    val count = visible[category.id] ?: 0
                    // A category whose every channel is hidden would only lead to an empty list.
                    if (count > 0 || (all[category.id] ?: 0) == 0) add(CarCategory(category.id, category.name, count))
                }
                visible[null]?.let { add(CarCategory(null, otherLabel, it)) }
            }
        }.subscribe(onChange)

    /** [categoryId] null means the channels that belong to no (existing) category. */
    fun observeChannels(
        playlistId: String,
        categoryId: String?,
        onChange: (List<Channel>) -> Unit,
    ): Cancellable =
        combine(
            repository.observeCategories(playlistId),
            repository.observeChannels(playlistId),
            hiddenIds,
        ) { categories: List<Category>, channels: List<Channel>, hidden: Set<String> ->
            val known = categories.map { it.id }.toSet()
            channels.filter { it.id !in hidden && it.categoryId.takeIf { id -> id in known } == categoryId }
        }.subscribe(onChange)

    fun observeFavorites(onChange: (List<Channel>) -> Unit): Cancellable =
        repository.observeFavorites().subscribe(onChange)

    fun observeRecents(onChange: (List<Channel>) -> Unit): Cancellable =
        repository.observeRecents().subscribe(onChange)

    /** The user's own videos, newest first. */
    fun observeLocalVideos(onChange: (List<LocalVideo>) -> Unit): Cancellable =
        (localVideos?.observeAll() ?: flowOf(emptyList())).subscribe(onChange)

    private fun <T> Flow<T>.subscribe(onChange: (T) -> Unit): Cancellable {
        val job = scope.launch { collect { onChange(it) } }
        return Cancellable { job.cancel() }
    }
}
