package com.alicious.streambox.data.repository

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import app.cash.sqldelight.coroutines.mapToOneOrNull
import com.alicious.streambox.data.local.toDomain
import com.alicious.streambox.db.StreamBoxDatabase
import com.alicious.streambox.domain.model.Category
import com.alicious.streambox.domain.model.Channel
import com.alicious.streambox.domain.model.Playlist
import com.alicious.streambox.domain.repository.PlaylistRepository
import com.alicious.streambox.domain.search.searchKey
import com.alicious.streambox.util.nowEpochMs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

class SqlDelightPlaylistRepository(
    private val database: StreamBoxDatabase,
    private val now: () -> Long = ::nowEpochMs,
) : PlaylistRepository {

    private val queries get() = database
    private val io = Dispatchers.IO

    override fun observePlaylists(): Flow<List<Playlist>> =
        queries.playlistQueries
            .selectAllWithChannelCount()
            .asFlow()
            .mapToList(io)
            .map { rows -> rows.map { it.toDomain() } }

    override fun observePlaylist(id: String): Flow<Playlist?> =
        queries.playlistQueries
            .selectById(id)
            .asFlow()
            .mapToOneOrNull(io)
            .map { entity ->
                entity?.let {
                    val count = queries.channelQueries.countByPlaylist(id).executeAsOne()
                    it.toDomain(channelCount = count)
                }
            }

    override fun observeCategories(playlistId: String): Flow<List<Category>> =
        queries.categoryQueries
            .selectByPlaylist(playlistId)
            .asFlow()
            .mapToList(io)
            .map { rows -> rows.map { it.toDomain() } }

    override fun observeChannels(
        playlistId: String,
        categoryId: String?,
        query: String?,
    ): Flow<List<Channel>> {
        val q = query?.trim().orEmpty()
        return when {
            q.isNotEmpty() ->
                queries.channelQueries
                    .searchByPlaylist(playlistId, q)
                    .asFlow()
                    .mapToList(io)
            categoryId != null ->
                queries.channelQueries
                    .selectByPlaylistAndCategory(playlistId, categoryId)
                    .asFlow()
                    .mapToList(io)
            else ->
                queries.channelQueries
                    .selectByPlaylist(playlistId)
                    .asFlow()
                    .mapToList(io)
        }.map { rows ->
            val mapped = rows.map { it.toDomain() }
            if (q.isNotEmpty() && categoryId != null) {
                mapped.filter { it.categoryId == categoryId }
            } else {
                mapped
            }
        }
    }

    override fun observeFavorites(): Flow<List<Channel>> =
        queries.channelQueries
            .selectFavorites()
            .asFlow()
            .mapToList(io)
            .map { rows -> rows.map { it.toDomain() } }

    override fun observeRecents(): Flow<List<Channel>> =
        queries.recentChannelQueries
            .selectRecentChannels()
            .asFlow()
            .mapToList(io)
            .map { rows -> rows.map { it.toDomain() } }

    override fun observeChannel(id: String): Flow<Channel?> =
        queries.channelQueries
            .selectById(id)
            .asFlow()
            .mapToOneOrNull(io)
            .map { it?.toDomain() }

    override suspend fun getPlaylist(id: String): Playlist? = withContext(io) {
        val entity = queries.playlistQueries.selectById(id).executeAsOneOrNull() ?: return@withContext null
        val count = queries.channelQueries.countByPlaylist(id).executeAsOne()
        entity.toDomain(channelCount = count)
    }

    override suspend fun getChannel(id: String): Channel? = withContext(io) {
        queries.channelQueries.selectById(id).executeAsOneOrNull()?.toDomain()
    }

    override suspend fun upsertPlaylist(playlist: Playlist) = withContext(io) { upsertPlaylistRows(playlist) }

    private fun upsertPlaylistRows(playlist: Playlist) {
        val existing = queries.playlistQueries.selectById(playlist.id).executeAsOneOrNull()
        if (existing == null) {
            queries.playlistQueries.insert(
                id = playlist.id,
                name = playlist.name,
                source_type = playlist.sourceType.name,
                m3u_url = playlist.m3uUrl,
                user_agent = playlist.userAgent,
                xtream_server_url = playlist.xtreamServerUrl,
                xtream_username = playlist.xtreamUsername,
                xtream_password = playlist.xtreamPassword,
                media_server_kind = playlist.mediaServerKind?.name,
                media_server_url = playlist.mediaServerUrl,
                media_server_user_id = playlist.mediaServerUserId,
                media_server_user_name = playlist.mediaServerUserName,
                created_at = playlist.createdAt,
                updated_at = playlist.updatedAt,
            )
        } else {
            queries.playlistQueries.update(
                name = playlist.name,
                source_type = playlist.sourceType.name,
                m3u_url = playlist.m3uUrl,
                user_agent = playlist.userAgent,
                xtream_server_url = playlist.xtreamServerUrl,
                xtream_username = playlist.xtreamUsername,
                xtream_password = playlist.xtreamPassword,
                media_server_kind = playlist.mediaServerKind?.name,
                media_server_url = playlist.mediaServerUrl,
                media_server_user_id = playlist.mediaServerUserId,
                media_server_user_name = playlist.mediaServerUserName,
                updated_at = playlist.updatedAt,
                id = playlist.id,
            )
        }
    }

    override suspend fun deletePlaylist(id: String) {
        withContext(io) {
            database.transaction {
                queries.recentChannelQueries.deleteByPlaylist(id)
                queries.channelHealthQueries.deleteByPlaylist(id)
                queries.channelQueries.deleteByPlaylist(id)
                queries.categoryQueries.deleteByPlaylist(id)
                queries.xtreamResumeQueries.deleteByPlaylist(id)
                queries.playlistQueries.deleteById(id)
            }
        }
    }

    override suspend fun replacePlaylistContent(
        playlistId: String, categories: List<Category>, channels: List<Channel>, preserveFavorites: Boolean,
    ) = withContext(io) {
        database.transaction { replaceContentRows(playlistId, categories, channels, preserveFavorites) }
    }

    override suspend fun replaceExistingPlaylistContent(
        playlist: Playlist, categories: List<Category>, channels: List<Channel>,
    ): Boolean = withContext(io) {
        database.transactionWithResult {
            if (queries.playlistQueries.selectById(playlist.id).executeAsOneOrNull() == null) false
            else {
                upsertPlaylistRows(playlist)
                replaceContentRows(playlist.id, categories, channels, true)
                true
            }
        }
    }

    private fun replaceContentRows(playlistId: String, categories: List<Category>, channels: List<Channel>, preserveFavorites: Boolean) {
        val favoriteIds = if (preserveFavorites) {
            queries.channelQueries
                .selectByPlaylist(playlistId)
                .executeAsList()
                .filter { it.is_favorite != 0L }
                .map { it.id }
                .toSet()
        } else {
            emptySet()
        }

        queries.channelQueries.deleteByPlaylist(playlistId)
        queries.categoryQueries.deleteByPlaylist(playlistId)

        categories.forEach { category ->
            queries.categoryQueries.insert(
                id = category.id,
                playlist_id = category.playlistId,
                name = category.name,
                sort_order = category.sortOrder,
            )
        }

        channels.forEach { channel ->
            val favorite = if (preserveFavorites && channel.id in favoriteIds) {
                1L
            } else if (channel.isFavorite) {
                1L
            } else {
                0L
            }
            queries.channelQueries.insert(
                id = channel.id,
                playlist_id = channel.playlistId,
                category_id = channel.categoryId,
                name = channel.name,
                stream_url = channel.streamUrl,
                logo_url = channel.logoUrl,
                is_favorite = favorite,
                sort_order = channel.sortOrder,
                search_name = searchKey(channel.name),
            )
        }
    }

    override suspend fun searchChannels(
        tokens: List<String>,
        limit: Int,
        hideUnavailable: Boolean,
    ): List<Channel> = withContext(io) {
        val t = tokens.filter { it.isNotEmpty() }.take(4)
        if (t.isEmpty() || limit <= 0) return@withContext emptyList()
        val prefix = t.joinToString(" ")
        val max = limit.toLong()
        val hide = if (hideUnavailable) 1L else 0L
        val q = queries.channelQueries
        when (t.size) {
            1 -> q.searchAll1(t[0], hide, prefix, max)
            2 -> q.searchAll2(t[0], t[1], hide, prefix, max)
            3 -> q.searchAll3(t[0], t[1], t[2], hide, prefix, max)
            else -> q.searchAll4(t[0], t[1], t[2], t[3], hide, prefix, max)
        }.executeAsList().map { it.toDomain() }
    }

    override suspend fun setFavorite(channelId: String, isFavorite: Boolean) {
        withContext(io) {
            queries.channelQueries.setFavorite(
                is_favorite = if (isFavorite) 1L else 0L,
                id = channelId,
            )
            Unit
        }
    }

    override suspend fun markWatched(channelId: String) {
        withContext(io) {
            database.transaction {
                queries.channelQueries.selectById(channelId).executeAsOneOrNull() ?: return@transaction
                // Strictly increasing so ordering holds even within one clock tick.
                val latest = queries.recentChannelQueries.selectMaxWatchedAt().executeAsOne().MAX ?: 0L
                queries.recentChannelQueries.upsert(
                    channel_id = channelId,
                    last_watched_at = maxOf(now(), latest + 1),
                )
                queries.recentChannelQueries.deleteOrphans()
                queries.recentChannelQueries.pruneBeyond(MAX_RECENTS)
            }
        }
    }

    companion object {
        const val MAX_RECENTS = 50L
    }
}
