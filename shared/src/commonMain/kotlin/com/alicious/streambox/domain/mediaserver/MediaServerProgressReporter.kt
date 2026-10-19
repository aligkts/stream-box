package com.alicious.streambox.domain.mediaserver

import com.alicious.streambox.data.mediaserver.MediaServerApi
import com.alicious.streambox.player.ServerEntry
import com.alicious.streambox.player.ServerProgressReporter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/**
 * Sends the session's start/progress/stop reports to the media server. Each call only queues the report and
 * returns at once; one coroutine in [scope] sends them in order. A missing connection sends nothing, and any
 * failure is dropped silently: the entry and connection hold the token, so nothing is logged.
 */
class MediaServerProgressReporter(
    private val accounts: MediaServerAccounts,
    private val api: MediaServerApi,
    scope: CoroutineScope,
) : ServerProgressReporter {
    private val queue = Channel<Report>(Channel.UNLIMITED)

    init {
        scope.launch {
            for (report in queue) send(report)
        }
    }

    override fun started(entry: ServerEntry, positionMillis: Long) {
        queue.trySend(Report(entry) { c -> api.reportStart(c, entry.itemId, positionMillis, entry.playSessionId) })
    }

    override fun progress(entry: ServerEntry, positionMillis: Long, paused: Boolean) {
        queue.trySend(
            Report(entry) { c ->
                api.reportProgress(c, entry.itemId, positionMillis, paused, entry.playSessionId)
            },
        )
    }

    override fun stopped(entry: ServerEntry, positionMillis: Long) {
        queue.trySend(Report(entry) { c -> api.reportStopped(c, entry.itemId, positionMillis, entry.playSessionId) })
    }

    private suspend fun send(report: Report) {
        try {
            val connection = accounts.connection(report.entry.playlistId) ?: return
            report.call(connection)
        } catch (_: CancellationException) {
            currentCoroutineContext().ensureActive()
        } catch (_: Throwable) {
            // Best effort: playback never waits for or fails because of the server.
        }
    }

    private class Report(
        val entry: ServerEntry,
        val call: suspend (MediaServerConnection) -> Unit,
    ) {
        override fun toString(): String = "Report(<redacted>)"
    }
}
