package com.alicious.streambox.domain.mediaserver

import com.alicious.streambox.domain.model.MediaServerKind

/**
 * A signed-in Jellyfin/Emby session. [toString] shows only the kind: the token, user id
 * and server URL must never reach logs or error text.
 */
data class MediaServerConnection(
    val kind: MediaServerKind,
    val baseUrl: String,
    val userId: String,
    val token: String,
    val deviceId: String,
) {
    override fun toString(): String = "MediaServerConnection(kind=$kind)"
}

enum class MediaNodeKind { LIBRARY, FOLDER, SERIES, SEASON, EPISODE, MOVIE, VIDEO }

data class MediaNode(
    val id: String,
    val name: String,
    val kind: MediaNodeKind,
    val playable: Boolean,
    val positionMillis: Long,
    val durationMillis: Long,
    val seasonNumber: Int?,
    val episodeNumber: Int?,
    val seriesName: String?,
    /** The file extension an Xtream movie or episode is served with; null for media servers. */
    val containerExtension: String? = null,
)

data class MediaPage(val items: List<MediaNode>, val total: Int)

/** "S1 · E3" for an episode with both numbers, otherwise null. */
val MediaNode.subtitle: String?
    get() {
        if (kind != MediaNodeKind.EPISODE) return null
        val season = seasonNumber ?: return null
        val episode = episodeNumber ?: return null
        return "S$season · E$episode"
    }

internal val playbackOrder: Comparator<MediaNode> =
    compareBy<MediaNode>({ it.seasonNumber ?: Int.MAX_VALUE }, { it.episodeNumber ?: Int.MAX_VALUE })
        .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }

/** Playable items only, by (season, episode, name); unnumbered items go last. */
fun orderForPlayback(nodes: List<MediaNode>): List<MediaNode> =
    nodes.filter { it.playable }.sortedWith(playbackOrder)
