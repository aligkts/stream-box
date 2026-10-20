package com.alicious.streambox.presentation.screens.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.alicious.streambox.data.mediaserver.MediaServerError
import com.alicious.streambox.data.mediaserver.MediaServerUrls
import com.alicious.streambox.data.mediaserver.mediaServerErrorText
import com.alicious.streambox.domain.library.LibrarySource
import com.alicious.streambox.domain.library.LibrarySources
import com.alicious.streambox.domain.mediaserver.MediaNode
import com.alicious.streambox.domain.mediaserver.MediaServerConnection
import com.alicious.streambox.domain.mediaserver.orderForPlayback
import com.alicious.streambox.domain.repository.PlaylistRepository
import com.alicious.streambox.player.PlaybackSession
import com.alicious.streambox.player.PlaybackState
import com.alicious.streambox.player.PlaybackSurface
import com.alicious.streambox.player.ServerEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * One screen of a media server. [path] is empty at the root (Continue watching + libraries). [password] only
 * lives here while the sign-in-again form is shown; it is cleared after each attempt and left out of [toString].
 */
data class MediaLibraryUi(
    val title: String = "",
    val path: List<MediaNode> = emptyList(),
    val continueWatching: List<MediaNode> = emptyList(),
    val items: List<MediaNode> = emptyList(),
    val total: Int = 0,
    val loading: Boolean = false,
    val error: MediaServerError? = null,
    val signInRequired: Boolean = false,
    val password: String = "",
) {
    val canLoadMore: Boolean get() = path.isNotEmpty() && !loading && error == null && items.size < total

    override fun toString(): String =
        "MediaLibraryUi(title=$title, path=${path.map { it.id }}, continueWatching=${continueWatching.size}, " +
            "items=${items.size}, total=$total, loading=$loading, error=$error, signInRequired=$signInRequired)"
}

/**
 * Browses one on-demand library (its [LibrarySource]) and plays its items in order through the [PlaybackSession].
 * Each visited level is kept, so going back shows it again at once, then quietly refreshes it. Nothing here logs:
 * the stream URLs carry credentials.
 */
class MediaLibraryViewModel(
    private val playlistId: String,
    private val sources: LibrarySources,
    private val session: PlaybackSession,
    private val playlists: PlaylistRepository? = null,
) : ViewModel() {

    private data class Level(
        val node: MediaNode?,
        val items: List<MediaNode> = emptyList(),
        val continueWatching: List<MediaNode> = emptyList(),
        val total: Int = 0,
        val loaded: Boolean = false,
    )

    private val _ui = MutableStateFlow(MediaLibraryUi(loading = true))
    val ui: StateFlow<MediaLibraryUi> = _ui.asStateFlow()

    private var levels: List<Level> = listOf(Level(node = null))
    private var serverName = ""
    /** Resolved on the first load; null until then or when the playlist has no library. */
    private var source: LibrarySource? = null

    /** Bumped by every navigation and load: a response for an older generation is dropped. */
    private var generation = 0
    private var loadJob: Job? = null
    private var signInJob: Job? = null
    /** The last failed load was a "Load more"; Retry repeats that instead of reloading the level. */
    private var failedAppend = false
    private var resumedOnce = false

    init {
        viewModelScope.launch {
            serverName = playlists?.getPlaylist(playlistId)?.name.orEmpty()
            if (levels.size == 1) _ui.update { it.copy(title = serverName) }
        }
        load(append = false)
    }

    fun open(node: MediaNode) {
        // A double tap must not push the same level twice.
        if (node.playable || levels.last().node?.id == node.id) return
        levels = levels + Level(node)
        publish()
        load(append = false)
    }

    /** Goes up one level. False at the root, so the screen pops itself. */
    fun back(): Boolean {
        if (levels.size <= 1) return false
        cancelLoad()
        levels = levels.dropLast(1)
        if (levels.last().loaded) {
            publish()
            _ui.update { it.copy(loading = false, error = if (it.signInRequired) it.error else null) }
            // Shown at once from the cache, then quietly brought up to date (e.g. Continue watching at the root).
            refresh()
        } else {
            load(append = false)
        }
        return true
    }

    fun loadMore() {
        val top = levels.last()
        if (top.node == null || !top.loaded || _ui.value.loading || top.items.size >= top.total) return
        load(append = true)
    }

    /**
     * Quietly reloads the current level (and Continue watching at the root) without clearing it, e.g. when
     * the screen shows again after playback, so progress and resume positions are current. Every item
     * already shown is fetched again. Failures keep what is shown.
     */
    fun refresh() {
        val top = levels.last()
        if (!top.loaded || _ui.value.loading || _ui.value.signInRequired || signInJob?.isActive == true) return
        cancelLoad()
        val gen = generation
        loadJob = viewModelScope.launch {
            try {
                val src = source() ?: return@launch
                if (gen != generation) return@launch
                var updated = fetch(src, top.copy(items = emptyList(), total = 0), append = false)
                while (updated.items.size < top.items.size && updated.items.size < updated.total) {
                    val next = fetch(src, updated, append = true)
                    if (next.items.size == updated.items.size) break
                    updated = next
                }
                if (gen != generation) return@launch
                levels = levels.dropLast(1) + updated
                publish()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Quiet: the list on screen stays as it was.
            }
        }
    }

    /** The screen became visible; every time after the first, [refresh]. */
    fun onScreenResumed() {
        if (resumedOnce) refresh() else resumedOnce = true
    }

    fun retry() {
        val top = levels.last()
        load(append = failedAppend && top.loaded)
    }

    fun onPasswordChange(value: String) {
        _ui.update { it.copy(password = value) }
    }

    fun signInAgain() {
        val password = _ui.value.password
        if (password.isEmpty() || signInJob?.isActive == true) return
        cancelLoad()
        _ui.update { it.copy(loading = true) }
        signInJob = viewModelScope.launch {
            val error = try {
                val src = source()
                if (src == null) MediaServerError.FAILED else src.signInAgain(password)
            } finally {
                _ui.update { it.copy(password = "") }
            }
            if (error == null) {
                _ui.update { it.copy(signInRequired = false, error = null) }
                load(append = false)
            } else {
                _ui.update { it.copy(loading = false, error = error) }
            }
        }
    }

    /**
     * Plays [node] with the playable items of the current list as its queue, in (season, episode, name)
     * order. A Continue watching item plays on its own. The item that is already playing is adopted
     * instead of restarted. True when the screen should open the player.
     */
    fun play(node: MediaNode): Boolean {
        if (!node.playable) return false
        val src = source ?: return false
        if (session.isPlayingServerItem(node.id)) return true
        val top = levels.last()
        val nodes = if (top.items.none { it.id == node.id } && top.continueWatching.any { it.id == node.id }) {
            listOf(node)
        } else {
            top.items
        }
        if (orderForPlayback(nodes).none { it.id == node.id }) return false
        // The source reads its connection fresh, so a token replaced by signing in again is used at once.
        viewModelScope.launch {
            val queue = try {
                src.queue(nodes, node)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null // Quiet, like a missing session: nothing starts.
            }
            val (entries, index) = queue ?: return@launch
            session.playServerItem(entries, index, PlaybackSurface.PHONE)
        }
        return true
    }

    private fun cancelLoad() {
        generation++
        loadJob?.cancel()
        loadJob = null
    }

    private fun publish() {
        val top = levels.last()
        _ui.update {
            it.copy(
                title = top.node?.name ?: serverName,
                path = levels.mapNotNull { level -> level.node },
                continueWatching = top.continueWatching,
                items = top.items,
                total = top.total,
            )
        }
    }

    private fun load(append: Boolean) {
        cancelLoad()
        val gen = generation
        val target = levels.last()
        _ui.update { it.copy(loading = true, error = if (it.signInRequired) it.error else null) }
        loadJob = viewModelScope.launch {
            try {
                val src = source()
                if (gen != generation) return@launch
                if (src == null) {
                    _ui.update { it.copy(loading = false, error = MediaServerError.FAILED) }
                    return@launch
                }
                val updated = fetch(src, target, append)
                if (gen != generation) return@launch
                levels = levels.dropLast(1) + updated
                failedAppend = false
                publish()
                _ui.update { it.copy(loading = false, error = null, signInRequired = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (gen != generation) return@launch
                val src = source
                val error = src?.error(e) ?: mediaServerErrorText(e)
                failedAppend = append
                _ui.update {
                    it.copy(
                        loading = false,
                        error = error,
                        signInRequired = it.signInRequired ||
                            (error == MediaServerError.SIGN_IN_AGAIN && src?.supportsSignInAgain == true),
                    )
                }
            }
        }
    }

    private suspend fun source(): LibrarySource? = source ?: sources.forPlaylist(playlistId)?.also { source = it }

    private suspend fun fetch(src: LibrarySource, target: Level, append: Boolean): Level {
        val parent = target.node
        if (parent == null) {
            val root = src.root()
            return target.copy(
                items = root.items,
                continueWatching = root.continueWatching,
                total = root.items.size,
                loaded = true,
            )
        }
        val base = if (append) target.items else emptyList()
        val page = src.children(parent, startIndex = base.size)
        val seen = base.mapTo(HashSet()) { it.id }
        val fresh = page.items.filter { seen.add(it.id) }
        val items = base + fresh
        // A page with nothing new ends paging, so a server with a wrong total cannot loop "Load more".
        val total = if (fresh.isEmpty()) items.size else page.total.coerceAtLeast(items.size)
        return target.copy(items = items, total = total, loaded = true)
    }
}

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
