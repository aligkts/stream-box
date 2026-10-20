package com.alicious.streambox.carplay

import com.alicious.streambox.data.mediaserver.MediaServerError
import com.alicious.streambox.domain.library.LibrarySource
import com.alicious.streambox.domain.library.LibrarySources
import com.alicious.streambox.domain.mediaserver.MediaNode
import com.alicious.streambox.domain.mediaserver.MediaNodeKind
import com.alicious.streambox.domain.mediaserver.orderForPlayback
import com.alicious.streambox.domain.mediaserver.playbackOrder
import com.alicious.streambox.player.PlaybackSession
import com.alicious.streambox.player.PlaybackSurface
import com.alicious.streambox.domain.library.isPlayingServerItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/** One level of a library for the car. [error] is a fixed English text: never a URL, token or exception. */
data class CarLibraryResult(
    val items: List<MediaNode>,
    val error: String?,
)

/**
 * Callback-based library browsing (any [LibrarySource]) for the car window. Callbacks run on [scope]'s dispatcher
 * (main in production). Each level shows at most [MAX_ITEMS] items: the car does not page. Nothing here logs: the
 * stream URLs carry credentials.
 */
class CarLibrary(
    private val sources: LibrarySources,
    private val session: PlaybackSession,
    private val scope: CoroutineScope,
) {
    /**
     * The last root list per server. Its playable items are Continue watching, which play on their own.
     * Touched only on [scope]'s dispatcher.
     */
    private val roots = mutableMapOf<String, List<MediaNode>>()

    /** The last tap's queue lookup; a newer tap cancels it. Touched only on [scope]'s dispatcher. */
    private var playJob: Job? = null

    /** [parent] null is the root: Continue watching first, then the libraries. */
    fun load(playlistId: String, parent: MediaNode?, onResult: (CarLibraryResult) -> Unit): Cancellable {
        val job = scope.launch {
            var source: LibrarySource? = null
            val result = try {
                val found = sources.forPlaylist(playlistId)
                source = found
                if (found == null) {
                    CarLibraryResult(emptyList(), FAILED)
                } else {
                    val items = if (parent == null) root(found).also { roots[playlistId] = it } else children(found, parent)
                    CarLibraryResult(items, null)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                CarLibraryResult(emptyList(), errorText(source?.error(e) ?: MediaServerError.FAILED))
            }
            ensureActive()
            onResult(result)
        }
        return Cancellable { job.cancel() }
    }

    /**
     * Plays [node] with the playable items of [items] as its queue, in (season, episode, name) order, like the
     * phone. A Continue watching item plays on its own; the item that is already playing is adopted. The source
     * reads its connection fresh for every tap, so a token replaced by signing in again is used at once.
     * [onStarted] (the car shows its player) runs at once for an adopted item, and otherwise on [scope]'s dispatcher
     * once the session was asked to play it: not when no queue comes, and not for a tap that a later tap replaced
     * (the last tap wins). False when [node] cannot play from [items].
     */
    fun play(playlistId: String, items: List<MediaNode>, node: MediaNode, onStarted: () -> Unit = {}): Boolean {
        if (!node.playable) return false
        if (session.isPlayingServerItem(playlistId, node.id)) {
            playJob?.cancel()
            onStarted()
            return true
        }
        val source = if (items == roots[playlistId]) listOf(node) else items
        if (orderForPlayback(source).none { it.id == node.id }) return false
        playJob?.cancel()
        playJob = scope.launch {
            val queue = try {
                sources.forPlaylist(playlistId)?.queue(source, node)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null // Quiet, like a missing session: nothing starts.
            }
            val (entries, index) = queue ?: return@launch
            ensureActive()
            session.playServerItem(entries, index, PlaybackSurface.CAR)
            onStarted()
        }
        return true
    }

    private suspend fun root(source: LibrarySource): List<MediaNode> {
        val root = source.root()
        return (root.continueWatching + root.items).take(MAX_ITEMS)
    }

    private suspend fun children(source: LibrarySource, parent: MediaNode): List<MediaNode> {
        val items = mutableListOf<MediaNode>()
        val seen = HashSet<String>()
        while (items.size < MAX_ITEMS) {
            val page = source.children(parent, startIndex = items.size)
            val fresh = page.items.filter { seen.add(it.id) }
            // A page with nothing new ends paging, so a server with a wrong total cannot loop.
            if (fresh.isEmpty()) break
            items += fresh
            if (items.size >= page.total) break
        }
        val capped = items.take(MAX_ITEMS)
        return if (parent.kind == MediaNodeKind.SEASON) capped.sortedWith(playbackOrder) else capped
    }

    private fun errorText(error: MediaServerError): String = when (error) {
        MediaServerError.SIGN_IN_AGAIN -> SIGN_IN_AGAIN
        MediaServerError.UNREACHABLE -> UNREACHABLE
        MediaServerError.ACCOUNT_REJECTED -> ACCOUNT_REJECTED
        else -> FAILED
    }

    companion object {
        const val MAX_ITEMS = 200
        const val SIGN_IN_AGAIN = "Sign in again on your phone."
        const val UNREACHABLE = "Can't reach the server."
        const val ACCOUNT_REJECTED = "Check this source on your phone."
        const val FAILED = "Something went wrong."
    }
}
