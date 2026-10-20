package com.alicious.streambox.domain.library

import com.alicious.streambox.domain.model.SourceType
import com.alicious.streambox.domain.repository.PlaylistRepository
import com.alicious.streambox.player.ServerEntry
import com.alicious.streambox.player.ServerProgressReporter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/**
 * Sends each playback report to the media-server reporter or the Xtream one, by the source type of the
 * entry's playlist. Each call only queues the report; one coroutine in [scope] routes them in order, so a
 * start, its progress and its stop reach the target in that order. The source type is cached per playlist;
 * an unknown playlist, or one of another type, is sent nowhere. Failures are dropped and nothing is logged.
 */
class RoutingProgressReporter(
    private val playlists: PlaylistRepository,
    private val mediaServer: ServerProgressReporter,
    private val xtream: ServerProgressReporter,
    scope: CoroutineScope,
) : ServerProgressReporter {
    private val queue = Channel<Report>(Channel.UNLIMITED)

    /** Only touched by the single consumer coroutine. */
    private val sourceTypes = mutableMapOf<String, SourceType>()

    init {
        scope.launch {
            for (report in queue) route(report)
        }
    }

    override fun started(entry: ServerEntry, positionMillis: Long) {
        queue.trySend(Report(entry.playlistId) { started(entry, positionMillis) })
    }

    override fun progress(entry: ServerEntry, positionMillis: Long, paused: Boolean) {
        queue.trySend(Report(entry.playlistId) { progress(entry, positionMillis, paused) })
    }

    override fun stopped(entry: ServerEntry, positionMillis: Long) {
        queue.trySend(Report(entry.playlistId) { stopped(entry, positionMillis) })
    }

    private suspend fun route(report: Report) {
        try {
            val target = when (sourceType(report.playlistId)) {
                SourceType.MEDIA_SERVER -> mediaServer
                SourceType.XTREAM -> xtream
                else -> null
            } ?: return
            report.call(target)
        } catch (_: CancellationException) {
            currentCoroutineContext().ensureActive()
        } catch (_: Throwable) {
            // Best effort: playback never waits for or fails because of reporting.
        }
    }

    /** A missing playlist is not cached, so one added later is still found. */
    private suspend fun sourceType(playlistId: String): SourceType? =
        sourceTypes[playlistId] ?: playlists.getPlaylist(playlistId)?.sourceType?.also { sourceTypes[playlistId] = it }

    private class Report(val playlistId: String, val call: ServerProgressReporter.() -> Unit) {
        override fun toString(): String = "Report(<redacted>)"
    }
}
