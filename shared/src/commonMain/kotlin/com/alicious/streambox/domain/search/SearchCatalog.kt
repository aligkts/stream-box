package com.alicious.streambox.domain.search

import com.alicious.streambox.domain.model.Channel
import com.alicious.streambox.domain.model.LocalVideo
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
 * The query is never logged or stored here. Unavailable channels are hidden in SQL when "Hide unavailable" is on.
 */
class SearchCatalog(
    private val repository: PlaylistRepository,
    private val localVideos: LocalVideoRepository,
    private val settings: SettingsRepository,
) {
    suspend fun search(query: String, channelLimit: Int): SearchResults {
        // One-letter tokens match almost everything, so they are dropped; nothing left means no results.
        val tokens = searchKey(query).split(' ').filter { it.length >= MIN_TOKEN_LENGTH }.take(MAX_TOKENS)
        if (tokens.isEmpty()) return SearchResults.EMPTY

        val channels = if (channelLimit <= 0) {
            emptyList()
        } else {
            val rows = repository.searchChannels(
                tokens = tokens,
                limit = channelLimit,
                hideUnavailable = settings.observeHideUnavailable().first(),
            )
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
        /** Shortest token that takes part in matching; also the minimum query length after normalization. */
        const val MIN_TOKEN_LENGTH = 2
        const val MAX_TOKENS = 4
        const val PHONE_LIMIT = 200
        const val CAR_LIMIT = 50
    }
}
