package com.alicious.streambox.data.local

import com.alicious.streambox.db.Category as CategoryEntity
import com.alicious.streambox.db.Channel as ChannelEntity
import com.alicious.streambox.db.Playlist as PlaylistEntity
import com.alicious.streambox.db.SelectAllWithChannelCount
import com.alicious.streambox.domain.model.Category
import com.alicious.streambox.domain.model.Channel
import com.alicious.streambox.domain.model.MediaServerKind
import com.alicious.streambox.domain.model.Playlist
import com.alicious.streambox.domain.model.SourceType

internal fun SelectAllWithChannelCount.toDomain(): Playlist =
    Playlist(
        id = id,
        name = name,
        sourceType = SourceType.fromStorage(source_type),
        m3uUrl = m3u_url,
        userAgent = user_agent,
        xtreamServerUrl = xtream_server_url,
        xtreamUsername = xtream_username,
        xtreamPassword = xtream_password,
        mediaServerKind = media_server_kind?.let(MediaServerKind::fromStorage),
        mediaServerUrl = media_server_url,
        mediaServerUserId = media_server_user_id,
        mediaServerUserName = media_server_user_name,
        createdAt = created_at,
        updatedAt = updated_at,
        channelCount = channel_count,
    )

internal fun PlaylistEntity.toDomain(channelCount: Long = 0): Playlist =
    Playlist(
        id = id,
        name = name,
        sourceType = SourceType.fromStorage(source_type),
        m3uUrl = m3u_url,
        userAgent = user_agent,
        xtreamServerUrl = xtream_server_url,
        xtreamUsername = xtream_username,
        xtreamPassword = xtream_password,
        mediaServerKind = media_server_kind?.let(MediaServerKind::fromStorage),
        mediaServerUrl = media_server_url,
        mediaServerUserId = media_server_user_id,
        mediaServerUserName = media_server_user_name,
        createdAt = created_at,
        updatedAt = updated_at,
        channelCount = channelCount,
    )

internal fun CategoryEntity.toDomain(): Category =
    Category(
        id = id,
        playlistId = playlist_id,
        name = name,
        sortOrder = sort_order,
    )

internal fun ChannelEntity.toDomain(): Channel =
    Channel(
        id = id,
        playlistId = playlist_id,
        categoryId = category_id,
        name = name,
        streamUrl = stream_url,
        logoUrl = logo_url,
        isFavorite = is_favorite != 0L,
        sortOrder = sort_order,
    )
