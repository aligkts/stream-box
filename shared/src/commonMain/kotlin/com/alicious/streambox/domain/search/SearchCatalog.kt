package com.alicious.streambox.domain.search

import com.alicious.streambox.domain.model.Channel
import com.alicious.streambox.domain.model.LocalVideo
import com.alicious.streambox.domain.repository.ChannelHealthRepository
import com.alicious.streambox.domain.repository.LocalVideoRepository
import com.alicious.streambox.domain.repository.PlaylistRepository
import com.alicious.streambox.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.first

data class ChannelHit(val channel: Channel, val playlistName: String)

data class SearchResults(val channels: List<ChannelHit>, val videos: List<LocalVideo>) {
    companion object {
        val EMPTY = SearchResults(emptyList(), emptyList())
    }
}

/**
 * Search across every playlist's channel names and the user's own video titles. Local data only: no network call.
 * The query is never logged or stored here.
 */
class SearchCatalog(
    private val repository: PlaylistRepository,
    private val localVideos: LocalVideoRepository,
    private val health: ChannelHealthRepository,
    private val settings: SettingsRepository,
) {
    suspend fun search(query: String, channelLimit: Int): SearchResults {
        val key = searchKey(query)
        if (key.length < MIN_QUERY_LENGTH) return SearchResults.EMPTY
        val tokens = key.split(' ').filter { it.isNotEmpty() }.take(MAX_TOKENS)

        val channels = if (channelLimit <= 0) {
            emptyList()
        } else {
            val hidden = if (settings.observeHideUnavailable().first()) health.observeUnavailableIds().first() else emptySet()
            // Over-fetch by the hidden count so the limit still fills after hidden rows are dropped.
            val rows = repository.searchChannels(tokens, channelLimit + hidden.size)
                .asSequence()
                .filter { it.id !in hidden }
                .take(channelLimit)
                .toList()
            if (rows.isEmpty()) {
                emptyList()
            } else {
                val names = repository.observePlaylists().first().associate { it.id to it.name }
                rows.map { ChannelHit(it, names[it.playlistId].orEmpty()) }
            }
        }

        val videos = localVideos.observeAll().first().filter { video ->
            val title = searchKey(video.title)
            tokens.all { title.contains(it) }
        }
        return SearchResults(channels, videos)
    }

    companion object {
        const val MIN_QUERY_LENGTH = 2
        const val MAX_TOKENS = 4
        const val PHONE_LIMIT = 200
        const val CAR_LIMIT = 50
    }
}
