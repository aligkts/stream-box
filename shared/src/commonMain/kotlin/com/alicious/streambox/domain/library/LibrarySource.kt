package com.alicious.streambox.domain.library

import com.alicious.streambox.data.mediaserver.MediaServerError
import com.alicious.streambox.domain.mediaserver.MediaNode
import com.alicious.streambox.domain.mediaserver.MediaPage
import com.alicious.streambox.domain.model.SourceType
import com.alicious.streambox.domain.repository.PlaylistRepository
import com.alicious.streambox.player.ServerEntry

/** The top level of a library: Continue watching first, then the libraries. */
data class LibraryRoot(val continueWatching: List<MediaNode>, val items: List<MediaNode>)

/**
 * One browsable on-demand library (a Jellyfin/Emby server, later an Xtream panel's movies and series). The phone
 * Library screen and the car window only talk to this. Failures surface as exceptions that [error] maps to a fixed
 * category; their messages are never shown or logged, since they may carry URLs or credentials.
 */
interface LibrarySource {
    suspend fun root(): LibraryRoot

    suspend fun children(parent: MediaNode, startIndex: Int): MediaPage

    /**
     * The session queue for playing [start] from [nodes]: the playable items in playback order and the index of
     * [start]. Null when [start] is not among them or the source cannot play right now.
     */
    suspend fun queue(nodes: List<MediaNode>, start: MediaNode): Pair<List<ServerEntry>, Int>?

    fun error(e: Throwable): MediaServerError

    /** True when a [MediaServerError.SIGN_IN_AGAIN] can be fixed by entering the password again. */
    val supportsSignInAgain: Boolean

    /** Null on success; [MediaServerError.FAILED] when [supportsSignInAgain] is false. */
    suspend fun signInAgain(password: String): MediaServerError?
}

/** Picks the [LibrarySource] for a playlist; null when the playlist has no on-demand library. */
fun interface LibrarySources {
    suspend fun forPlaylist(playlistId: String): LibrarySource?
}

/** Chooses by the playlist's [SourceType]: media servers and (from P2.3) Xtream sources have a library. */
class DefaultLibrarySources(
    private val playlists: PlaylistRepository,
    private val mediaServer: (String) -> LibrarySource,
    private val xtream: (String) -> LibrarySource?,
) : LibrarySources {
    override suspend fun forPlaylist(playlistId: String): LibrarySource? {
        val playlist = playlists.getPlaylist(playlistId) ?: return null
        return when (playlist.sourceType) {
            SourceType.MEDIA_SERVER -> mediaServer(playlistId)
            SourceType.XTREAM -> xtream(playlistId)
            else -> null
        }
    }
}
