package com.alicious.streambox.domain.repository

import com.alicious.streambox.domain.model.Category
import com.alicious.streambox.domain.model.Channel
import com.alicious.streambox.domain.model.Playlist
import kotlinx.coroutines.flow.Flow

interface PlaylistRepository {
    fun observePlaylists(): Flow<List<Playlist>>
    fun observePlaylist(id: String): Flow<Playlist?>
    fun observeCategories(playlistId: String): Flow<List<Category>>
    fun observeChannels(
        playlistId: String,
        categoryId: String? = null,
        query: String? = null,
    ): Flow<List<Channel>>
    fun observeFavorites(): Flow<List<Channel>>
    fun observeChannel(id: String): Flow<Channel?>

    /** Recently watched channels, newest first. */
    fun observeRecents(): Flow<List<Channel>>

    suspend fun getPlaylist(id: String): Playlist?
    suspend fun getChannel(id: String): Channel?

    suspend fun upsertPlaylist(playlist: Playlist)
    suspend fun deletePlaylist(id: String)

    /**
     * Replaces all categories/channels for a playlist in one transaction.
     * Favorite flags for matching channel ids are preserved when [preserveFavorites] is true.
     */
    suspend fun replacePlaylistContent(
        playlistId: String,
        categories: List<Category>,
        channels: List<Channel>,
        preserveFavorites: Boolean = true,
    )

    /** Atomically refreshes an existing source and its content; a late result cannot recreate a deleted source. */
    suspend fun replaceExistingPlaylistContent(playlist: Playlist, categories: List<Category>, channels: List<Channel>): Boolean

    /**
     * Channels across all playlists whose normalized name contains every token (at most 4 are used). Tokens must
     * already be normalized with `searchKey`. Ordered: name starts with the tokens, then favorites, then name.
     * With [hideUnavailable], channels the health check marked unavailable are left out (in SQL, before the limit).
     */
    suspend fun searchChannels(tokens: List<String>, limit: Int, hideUnavailable: Boolean = false): List<Channel>

    suspend fun setFavorite(channelId: String, isFavorite: Boolean)

    /** Records [channelId] as just watched. Unknown ids are ignored. */
    suspend fun markWatched(channelId: String)
}
