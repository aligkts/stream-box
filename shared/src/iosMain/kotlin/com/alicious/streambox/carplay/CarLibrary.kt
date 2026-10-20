package com.alicious.streambox.carplay

import com.alicious.streambox.data.mediaserver.MediaServerApi
import com.alicious.streambox.data.mediaserver.MediaServerError
import com.alicious.streambox.data.mediaserver.mediaServerErrorText
import com.alicious.streambox.domain.mediaserver.MediaNode
import com.alicious.streambox.domain.mediaserver.MediaNodeKind
import com.alicious.streambox.domain.mediaserver.MediaServerAccounts
import com.alicious.streambox.domain.mediaserver.MediaServerConnection
import com.alicious.streambox.domain.mediaserver.orderForPlayback
import com.alicious.streambox.domain.mediaserver.playbackOrder
import com.alicious.streambox.player.PlaybackSession
import com.alicious.streambox.player.PlaybackSurface
import com.alicious.streambox.presentation.screens.library.isPlayingServerItem
import com.alicious.streambox.presentation.screens.library.serverQueue
import com.alicious.streambox.util.randomId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/** One level of a media server for the car. [error] is a fixed English text: never a URL, token or exception. */
data class CarLibraryResult(
    val items: List<MediaNode>,
    val error: String?,
)

/**
 * Callback-based Jellyfin/Emby browsing for the car window. Callbacks run on [scope]'s dispatcher (main in
 * production). Each level shows at most [MAX_ITEMS] items: the car does not page. Nothing here logs: the
 * connection and the stream URLs carry the token.
 */
class CarLibrary(
    private val accounts: MediaServerAccounts,
    private val api: MediaServerApi,
    private val session: PlaybackSession,
    private val scope: CoroutineScope,
    private val newPlaySessionId: () -> String = ::randomId,
) {
    /**
     * The last root list per server. Its playable items are Continue watching, which play on their own.
     * Touched only on [scope]'s dispatcher.
     */
    private val roots = mutableMapOf<String, List<MediaNode>>()

    /** [parent] null is the root: Continue watching first, then the libraries. */
    fun load(playlistId: String, parent: MediaNode?, onResult: (CarLibraryResult) -> Unit): Cancellable {
        val job = scope.launch {
            val result = try {
                val c = accounts.connection(playlistId)
                if (c == null) {
                    CarLibraryResult(emptyList(), SIGN_IN_AGAIN)
                } else {
                    val items = if (parent == null) root(c).also { roots[playlistId] = it } else children(c, parent)
                    CarLibraryResult(items, null)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                CarLibraryResult(emptyList(), errorText(e))
            }
            ensureActive()
            onResult(result)
        }
        return Cancellable { job.cancel() }
    }

    /**
     * Plays [node] with the playable items of [items] as its queue, in (season, episode, name) order, like the
     * phone. A Continue watching item plays on its own; the item that is already playing is adopted. The
     * connection is read fresh for every tap, so a token replaced by signing in again is used at once.
     * True when it plays or adopts (the car then shows its player); false when [node] cannot play from [items].
     */
    fun play(playlistId: String, items: List<MediaNode>, node: MediaNode): Boolean {
        if (!node.playable) return false
        if (session.isPlayingServerItem(node.id)) return true
        val source = if (items == roots[playlistId]) listOf(node) else items
        if (orderForPlayback(source).none { it.id == node.id }) return false
        scope.launch {
            val c = accounts.connection(playlistId) ?: return@launch
            start(playlistId, c, source, node)
        }
        return true
    }

    private fun start(playlistId: String, c: MediaServerConnection, source: List<MediaNode>, node: MediaNode) {
        val (entries, index) = serverQueue(playlistId, c, source, node, newPlaySessionId) ?: return
        session.playServerItem(entries, index, PlaybackSurface.CAR)
    }

    private suspend fun root(c: MediaServerConnection): List<MediaNode> {
        val libraries = api.libraries(c)
        val resume = try {
            api.continueWatching(c)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Continue watching is extra: only an ended session stops the root from showing.
            if (mediaServerErrorText(e) == MediaServerError.SIGN_IN_AGAIN) throw e
            emptyList()
        }
        return (resume + libraries).take(MAX_ITEMS)
    }

    private suspend fun children(c: MediaServerConnection, parent: MediaNode): List<MediaNode> {
        val items = mutableListOf<MediaNode>()
        val seen = HashSet<String>()
        while (items.size < MAX_ITEMS) {
            val page = api.children(c, parent, startIndex = items.size)
            val fresh = page.items.filter { seen.add(it.id) }
            // A page with nothing new ends paging, so a server with a wrong total cannot loop.
            if (fresh.isEmpty()) break
            items += fresh
            if (items.size >= page.total) break
        }
        val capped = items.take(MAX_ITEMS)
        return if (parent.kind == MediaNodeKind.SEASON) capped.sortedWith(playbackOrder) else capped
    }

    private fun errorText(e: Throwable): String = when (mediaServerErrorText(e)) {
        MediaServerError.SIGN_IN_AGAIN -> SIGN_IN_AGAIN
        MediaServerError.UNREACHABLE -> UNREACHABLE
        else -> FAILED
    }

    companion object {
        const val MAX_ITEMS = 200
        const val SIGN_IN_AGAIN = "Sign in again on your phone."
        const val UNREACHABLE = "Can't reach the server."
        const val FAILED = "Something went wrong."
    }
}
