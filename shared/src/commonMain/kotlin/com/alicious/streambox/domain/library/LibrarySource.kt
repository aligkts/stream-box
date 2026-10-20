package com.alicious.streambox.domain.library

import com.alicious.streambox.data.mediaserver.MediaServerError
import com.alicious.streambox.domain.mediaserver.MediaNode
import com.alicious.streambox.domain.mediaserver.MediaPage
import com.alicious.streambox.domain.model.SourceType
import com.alicious.streambox.domain.repository.PlaylistRepository
import com.alicious.streambox.player.ServerEntry
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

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

/**
 * Chooses by the playlist's [SourceType]: media servers and (from P2.3) Xtream sources have a library.
 *
 * One Xtream source is kept per playlist, so its `get_series_info` cache survives the car's separate lookups per
 * level. It is rebuilt when the playlist's Xtream URL, username or password change, and dropped once a lookup finds
 * the playlist gone. Only a hash of the credentials is kept here, never the values.
 */
class DefaultLibrarySources(
    private val playlists: PlaylistRepository,
    private val mediaServer: (String) -> LibrarySource,
    private val xtream: (String) -> LibrarySource?,
) : LibrarySources {
    private val lock = Mutex()
    private val xtreamSources = mutableMapOf<String, Pair<Int, LibrarySource>>()

    override suspend fun forPlaylist(playlistId: String): LibrarySource? {
        val playlist = playlists.getPlaylist(playlistId)
        if (playlist?.sourceType != SourceType.XTREAM) lock.withLock { xtreamSources.remove(playlistId) }
        return when (playlist?.sourceType) {
            null -> null
            SourceType.MEDIA_SERVER -> mediaServer(playlistId)
            SourceType.XTREAM -> lock.withLock {
                val key = listOf(playlist.xtreamServerUrl, playlist.xtreamUsername, playlist.xtreamPassword).hashCode()
                xtreamSources[playlistId]?.takeIf { it.first == key }?.second
                    ?: xtream(playlistId)?.also { xtreamSources[playlistId] = key to it }
                    ?: run { xtreamSources.remove(playlistId); null }
            }
            else -> null
        }
    }
}
