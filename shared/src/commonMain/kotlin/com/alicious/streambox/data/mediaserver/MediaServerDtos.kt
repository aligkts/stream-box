package com.alicious.streambox.data.mediaserver

import com.alicious.streambox.domain.mediaserver.MediaNode
import com.alicious.streambox.domain.mediaserver.MediaNodeKind
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Server time unit: 10,000 ticks = 1 ms. */
internal const val TICKS_PER_MILLI = 10_000L

@Serializable
internal data class PublicInfoDto(
    @SerialName("ProductName") val productName: String? = null,
    @SerialName("ServerName") val serverName: String? = null,
)

@Serializable
internal data class AuthenticateByNameDto(
    @SerialName("Username") val username: String,
    @SerialName("Pw") val pw: String,
)

@Serializable
internal data class AuthResultDto(
    @SerialName("User") val user: AuthUserDto? = null,
    @SerialName("AccessToken") val accessToken: String? = null,
)

@Serializable
internal data class AuthUserDto(
    @SerialName("Id") val id: String? = null,
    @SerialName("Name") val name: String? = null,
)

@Serializable
internal data class ItemsResultDto(
    @SerialName("Items") val items: List<ItemDto> = emptyList(),
    @SerialName("TotalRecordCount") val totalRecordCount: Int? = null,
)

@Serializable
internal data class ItemDto(
    @SerialName("Id") val id: String? = null,
    @SerialName("Name") val name: String? = null,
    @SerialName("Type") val type: String? = null,
    @SerialName("RunTimeTicks") val runTimeTicks: Long? = null,
    @SerialName("ParentIndexNumber") val parentIndexNumber: Int? = null,
    @SerialName("IndexNumber") val indexNumber: Int? = null,
    @SerialName("SeriesName") val seriesName: String? = null,
    @SerialName("UserData") val userData: UserDataDto? = null,
)

@Serializable
internal data class UserDataDto(
    @SerialName("PlaybackPositionTicks") val playbackPositionTicks: Long? = null,
)

@Serializable
internal data class PlaybackReportDto(
    @SerialName("ItemId") val itemId: String,
    @SerialName("PositionTicks") val positionTicks: Long,
    @SerialName("IsPaused") val isPaused: Boolean,
    @SerialName("PlaySessionId") val playSessionId: String,
)

internal fun kindForType(type: String?): MediaNodeKind? = when (type) {
    "CollectionFolder", "UserView" -> MediaNodeKind.LIBRARY
    "Folder", "BoxSet" -> MediaNodeKind.FOLDER
    "Series" -> MediaNodeKind.SERIES
    "Season" -> MediaNodeKind.SEASON
    "Episode" -> MediaNodeKind.EPISODE
    "Movie" -> MediaNodeKind.MOVIE
    "Video", "MusicVideo" -> MediaNodeKind.VIDEO
    else -> null
}

/** Null for items of an unsupported type or without an id. */
internal fun ItemDto.toMediaNode(): MediaNode? {
    val kind = kindForType(type) ?: return null
    val itemId = id?.takeIf { it.isNotBlank() } ?: return null
    val episode = kind == MediaNodeKind.EPISODE
    return MediaNode(
        id = itemId,
        name = name.orEmpty(),
        kind = kind,
        playable = kind == MediaNodeKind.EPISODE || kind == MediaNodeKind.MOVIE || kind == MediaNodeKind.VIDEO,
        positionMillis = (userData?.playbackPositionTicks ?: 0L) / TICKS_PER_MILLI,
        durationMillis = (runTimeTicks ?: 0L) / TICKS_PER_MILLI,
        seasonNumber = when (kind) {
            MediaNodeKind.EPISODE -> parentIndexNumber
            MediaNodeKind.SEASON -> indexNumber
            else -> null
        },
        episodeNumber = if (episode) indexNumber else null,
        seriesName = seriesName,
    )
}
