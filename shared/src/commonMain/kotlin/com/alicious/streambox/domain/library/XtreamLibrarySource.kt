package com.alicious.streambox.domain.library

import com.alicious.streambox.data.mediaserver.MediaServerError
import com.alicious.streambox.data.xtream.XtreamAccount
import com.alicious.streambox.data.xtream.XtreamCategory
import com.alicious.streambox.data.xtream.XtreamSeriesInfo
import com.alicious.streambox.data.xtream.XtreamUrlBuilder
import com.alicious.streambox.data.xtream.XtreamVodApi
import com.alicious.streambox.data.xtream.XtreamVodAuthException
import com.alicious.streambox.data.xtream.XtreamVodHttpException
import com.alicious.streambox.data.xtream.XtreamVodUnreachableException
import com.alicious.streambox.domain.mediaserver.MediaNode
import com.alicious.streambox.domain.mediaserver.MediaNodeKind
import com.alicious.streambox.domain.mediaserver.MediaPage
import com.alicious.streambox.domain.mediaserver.orderForPlayback
import com.alicious.streambox.domain.mediaserver.playbackOrder
import com.alicious.streambox.domain.model.Playlist
import com.alicious.streambox.domain.repository.XtreamResumeRepository
import com.alicious.streambox.player.ServerEntry
import com.alicious.streambox.player.resumeFrom
import com.alicious.streambox.util.randomId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** The playlist's stored Xtream account; null when its URL, username or password is missing. */
fun Playlist.xtreamAccount(): XtreamAccount? {
    val url = xtreamServerUrl?.takeIf { it.isNotBlank() } ?: return null
    val user = xtreamUsername?.takeIf { it.isNotBlank() } ?: return null
    val pass = xtreamPassword ?: return null
    return XtreamAccount(url, user, pass)
}

/**
 * The playable-item part of the Xtream node id scheme: `vod:<stream_id>.<ext>` for a movie and
 * `ep:<episode_id>.<ext>` for an episode. The extension is always present (`mp4` when the panel gives none), so
 * the id alone rebuilds the stream URL. The same string is the node id, the [ServerEntry.itemId] and the
 * `xtream_resume.item_id`, so Continue watching rows play without another panel call and "already playing" is
 * recognised. If the panel later serves the item with another extension, its old resume row simply stops matching.
 *
 * The other node ids are `vod` / `series` (the two libraries), `vodcat:<id>` / `sercat:<id>` (categories),
 * `series:<series_id>` and `season:<series_id>:<n>`.
 */
data class XtreamItemId(val kind: Kind, val id: String, val extension: String) {
    enum class Kind(val prefix: String) { MOVIE("vod:"), EPISODE("ep:") }

    override fun toString(): String = "${kind.prefix}$id.$extension"

    companion object {
        fun movie(streamId: String, extension: String?): String = XtreamItemId(Kind.MOVIE, streamId, ext(extension)).toString()

        fun episode(episodeId: String, extension: String?): String =
            XtreamItemId(Kind.EPISODE, episodeId, ext(extension)).toString()

        /** Null for any id that is not a playable Xtream item. The id may contain dots; the extension cannot. */
        fun parse(value: String): XtreamItemId? {
            val kind = Kind.entries.firstOrNull { value.startsWith(it.prefix) } ?: return null
            val rest = value.removePrefix(kind.prefix)
            val dot = rest.lastIndexOf('.')
            if (dot <= 0 || dot == rest.lastIndex) return null
            return XtreamItemId(kind, rest.substring(0, dot), rest.substring(dot + 1))
        }

        /** Letters and digits only, so the last dot of an id always starts the extension. */
        private fun ext(raw: String?): String = raw.orEmpty().filter { it.isLetterOrDigit() }.ifEmpty { "mp4" }
    }
}

/**
 * An Xtream panel's movies and series as a [LibrarySource] (Decision 2). The account is read fresh for every
 * call. Lists come whole from the panel and are paged here in slices of [PAGE_SIZE]; a first page always fetches
 * again (refresh), later pages reuse the list the first one fetched. `get_series_info` is cached per series for
 * the source's lifetime, so opening a season costs no call. Resume spots are local ([XtreamResumeRepository]).
 * Nothing here logs: the account and stream URLs carry the credentials.
 */
class XtreamLibrarySource(
    private val playlistId: String,
    private val account: suspend () -> XtreamAccount?,
    private val api: XtreamVodApi,
    private val resume: XtreamResumeRepository,
    private val newPlaySessionId: () -> String = ::randomId,
) : LibrarySource {

    private val lock = Mutex()
    /** Series info by series id, most recently used last. Bounded and refreshed on each series open. */
    private val seriesInfo = LinkedHashMap<String, XtreamSeriesInfo>()

    /** The last few whole lists by parent id, for pages after the first. Bounded: panels list thousands. */
    private val lists = LinkedHashMap<String, List<MediaNode>>()

    override val supportsSignInAgain: Boolean get() = false

    override suspend fun signInAgain(password: String): MediaServerError? = MediaServerError.FAILED

    override suspend fun root(): LibraryRoot {
        val continueWatching = try {
            resume.continueWatching(playlistId).mapNotNull { row ->
                val item = XtreamItemId.parse(row.itemId) ?: return@mapNotNull null
                playable(
                    item = item,
                    name = row.title,
                    positionMillis = resumeFrom(row.positionMillis, row.durationMillis),
                    durationMillis = row.durationMillis,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList() // Continue watching is extra: the libraries still show.
        }
        return LibraryRoot(continueWatching, listOf(library(MOVIES_ID, "Movies"), library(SERIES_ID, "Series")))
    }

    override suspend fun children(parent: MediaNode, startIndex: Int): MediaPage {
        val start = startIndex.coerceAtLeast(0)
        val all = (if (start > 0) lock.withLock { lists[parent.id] } else null) ?: load(parent, refresh = start == 0).also { remember(parent.id, it) }
        val page = all.drop(start).take(PAGE_SIZE)
        return MediaPage(withPositions(page), all.size)
    }

    override suspend fun queue(nodes: List<MediaNode>, start: MediaNode): Pair<List<ServerEntry>, Int>? {
        val a = account() ?: return null
        val ordered = orderForPlayback(nodes).mapNotNull { node -> XtreamItemId.parse(node.id)?.let { node to it } }
        val index = ordered.indexOfFirst { it.first.id == start.id }
        if (index < 0) return null
        val entries = ordered.map { (node, item) ->
            val url = when (item.kind) {
                XtreamItemId.Kind.MOVIE -> XtreamUrlBuilder.movieUrl(a.baseUrl, a.username, a.password, item.id, item.extension)
                XtreamItemId.Kind.EPISODE -> XtreamUrlBuilder.episodeUrl(a.baseUrl, a.username, a.password, item.id, item.extension)
            }
            ServerEntry(
                playlistId = playlistId,
                itemId = node.id,
                title = node.name,
                startMillis = node.positionMillis,
                durationMillis = node.durationMillis,
                playSessionId = newPlaySessionId(),
                candidates = listOf(url),
            )
        }
        return entries to index
    }

    override fun error(e: Throwable): MediaServerError = when (e) {
        is XtreamVodAuthException, is MissingAccountException -> MediaServerError.ACCOUNT_REJECTED
        is XtreamVodHttpException -> if (e.code == 401 || e.code == 403) MediaServerError.ACCOUNT_REJECTED else MediaServerError.FAILED
        is XtreamVodUnreachableException -> MediaServerError.UNREACHABLE
        else -> MediaServerError.FAILED
    }

    override fun toString(): String = "XtreamLibrarySource(playlistId=$playlistId)"

    /**
     * Every child of [parent], unpaged and without resume positions. [refresh] (a first page) fetches a series'
     * info again; its seasons then read the fresh copy, so series → season is still one call.
     */
    private suspend fun load(parent: MediaNode, refresh: Boolean): List<MediaNode> {
        val id = parent.id
        return when {
            id == MOVIES_ID -> api.vodCategories(requireAccount()).map { folder(VOD_CATEGORY, it) }
            id == SERIES_ID -> api.seriesCategories(requireAccount()).map { folder(SERIES_CATEGORY, it) }
            id.startsWith(VOD_CATEGORY) -> api.vodStreams(requireAccount(), id.removePrefix(VOD_CATEGORY)).mapNotNull { vod ->
                XtreamItemId.parse(XtreamItemId.movie(vod.streamId, vod.containerExtension))?.let { playable(it, vod.name) }
            }
            id.startsWith(SERIES_CATEGORY) -> api.series(requireAccount(), id.removePrefix(SERIES_CATEGORY)).map { s ->
                container("$SERIES${s.seriesId}", s.name, MediaNodeKind.SERIES)
            }
            id.startsWith(SERIES) -> {
                val seriesId = id.removePrefix(SERIES)
                val info = info(seriesId, refresh)
                info.seasons.filter { n -> info.episodes.any { it.season == n } }.map { n ->
                    container("$SEASON$seriesId:$n", "Season $n", MediaNodeKind.SEASON)
                        .copy(seasonNumber = n, seriesName = parent.name)
                }
            }
            id.startsWith(SEASON) -> {
                val rest = id.removePrefix(SEASON)
                val seriesId = rest.substringBeforeLast(':')
                val season = rest.substringAfterLast(':').toIntOrNull() ?: return emptyList()
                info(seriesId).episodes.filter { it.season == season }.mapNotNull { ep ->
                    val item = XtreamItemId.parse(XtreamItemId.episode(ep.id, ep.containerExtension)) ?: return@mapNotNull null
                    playable(
                        item = item,
                        name = ep.title,
                        durationMillis = (ep.durationSecs ?: 0L).coerceAtLeast(0) * 1000,
                    ).copy(seasonNumber = ep.season, episodeNumber = ep.episodeNum, seriesName = parent.seriesName)
                }.sortedWith(playbackOrder)
            }
            else -> emptyList()
        }
    }

    /** An info without episodes is never cached, so a panel that answered empty is asked again next time. */
    private suspend fun info(seriesId: String, refresh: Boolean = false): XtreamSeriesInfo = lock.withLock {
        val cached = seriesInfo.remove(seriesId)?.takeUnless { refresh }
        val info = cached ?: api.seriesInfo(requireAccount(), seriesId)
        if (info.episodes.isNotEmpty()) {
            seriesInfo[seriesId] = info
            while (seriesInfo.size > MAX_SERIES) seriesInfo.remove(seriesInfo.keys.first())
        }
        info
    }

    private suspend fun remember(parentId: String, list: List<MediaNode>) = lock.withLock {
        lists.remove(parentId)
        lists[parentId] = list
        while (lists.size > MAX_LISTS) lists.remove(lists.keys.first())
    }

    /**
     * Local resume spots onto playable nodes. A panel duration (episodes) wins over the stored one; otherwise the
     * stored one (filled in from the player during playback) or 0.
     */
    private suspend fun withPositions(page: List<MediaNode>): List<MediaNode> {
        if (page.none { it.playable }) return page
        val saved = try {
            resume.positions(playlistId)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyMap() // Positions are extra, like Continue watching: the list still shows.
        }
        return page.map { node ->
            if (!node.playable) return@map node
            val (position, stored) = saved[node.id] ?: (0L to 0L)
            val duration = if (node.durationMillis > 0) node.durationMillis else stored
            node.copy(positionMillis = resumeFrom(position, duration), durationMillis = duration)
        }
    }

    private suspend fun requireAccount(): XtreamAccount = account() ?: throw MissingAccountException()

    private fun library(id: String, name: String) = container(id, name, MediaNodeKind.LIBRARY)

    private fun folder(prefix: String, category: XtreamCategory) = container("$prefix${category.id}", category.name, MediaNodeKind.FOLDER)

    private fun container(id: String, name: String, kind: MediaNodeKind) = MediaNode(
        id = id, name = name, kind = kind, playable = false, positionMillis = 0, durationMillis = 0,
        seasonNumber = null, episodeNumber = null, seriesName = null,
    )

    private fun playable(item: XtreamItemId, name: String, positionMillis: Long = 0, durationMillis: Long = 0) = MediaNode(
        id = item.toString(),
        name = name,
        kind = if (item.kind == XtreamItemId.Kind.MOVIE) MediaNodeKind.MOVIE else MediaNodeKind.EPISODE,
        playable = true,
        positionMillis = positionMillis,
        durationMillis = durationMillis,
        seasonNumber = null,
        episodeNumber = null,
        seriesName = null,
        containerExtension = item.extension,
    )

    /** The playlist has no Xtream URL, username or password. Fixed message: never a credential. */
    private class MissingAccountException : Exception("Xtream account missing")

    companion object {
        const val PAGE_SIZE = 100
        private const val MAX_LISTS = 4
        private const val MAX_SERIES = 32
        const val MOVIES_ID = "vod"
        const val SERIES_ID = "series"
        private const val VOD_CATEGORY = "vodcat:"
        private const val SERIES_CATEGORY = "sercat:"
        private const val SERIES = "series:"
        private const val SEASON = "season:"
    }
}
