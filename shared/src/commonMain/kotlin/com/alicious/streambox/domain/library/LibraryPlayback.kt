package com.alicious.streambox.domain.library

import com.alicious.streambox.data.mediaserver.MediaServerUrls
import com.alicious.streambox.domain.mediaserver.MediaNode
import com.alicious.streambox.domain.mediaserver.MediaServerConnection
import com.alicious.streambox.domain.mediaserver.orderForPlayback
import com.alicious.streambox.player.PlaybackSession
import com.alicious.streambox.player.PlaybackState
import com.alicious.streambox.player.ServerEntry

/**
 * True while [itemId] is the session's server item and has not failed, ended or played to its end (AVPlayer
 * reports that as Paused): tapping it again adopts it instead of restarting. The session does not expose the
 * item's source, so only the item id is compared.
 */
internal fun PlaybackSession.isPlayingServerItem(itemId: String): Boolean {
    val current = state.value
    return external.value?.serverItemId == itemId && current !is PlaybackState.Error && current != PlaybackState.Ended &&
        !isLocalVideoFinished()
}

/**
 * The session queue for playing [start] from [nodes]: the playable items in playback order, each with
 * `[direct, transcode]` candidates and its own play session id. Null when [start] is not among them.
 */
internal fun serverQueue(
    playlistId: String,
    connection: MediaServerConnection,
    nodes: List<MediaNode>,
    start: MediaNode,
    newPlaySessionId: () -> String,
): Pair<List<ServerEntry>, Int>? {
    val ordered = orderForPlayback(nodes)
    val index = ordered.indexOfFirst { it.id == start.id }
    if (index < 0) return null
    val entries = ordered.map { node ->
        val playSessionId = newPlaySessionId()
        ServerEntry(
            playlistId = playlistId,
            itemId = node.id,
            title = node.name,
            startMillis = node.positionMillis,
            durationMillis = node.durationMillis,
            playSessionId = playSessionId,
            candidates = listOf(
                MediaServerUrls.direct(connection, node.id),
                MediaServerUrls.transcode(connection, node.id, playSessionId),
            ),
        )
    }
    return entries to index
}
