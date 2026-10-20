package com.alicious.streambox.domain.library

import com.alicious.streambox.domain.repository.XtreamResumeRepository
import com.alicious.streambox.player.ServerEntry
import com.alicious.streambox.player.ServerProgressReporter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/**
 * Saves Xtream playback spots locally on start, progress and stop. Each call only queues the save and returns
 * at once; one coroutine in [scope] writes them in order. Failures are dropped silently and nothing is logged:
 * the entry's candidates carry the account credentials.
 */
class XtreamResumeReporter(
    private val repo: XtreamResumeRepository,
    scope: CoroutineScope,
) : ServerProgressReporter {
    private val queue = Channel<Save>(Channel.UNLIMITED)

    init {
        scope.launch {
            for (save in queue) write(save)
        }
    }

    override fun started(entry: ServerEntry, positionMillis: Long) {
        queue.trySend(Save(entry, positionMillis))
    }

    override fun progress(entry: ServerEntry, positionMillis: Long, paused: Boolean) {
        queue.trySend(Save(entry, positionMillis))
    }

    override fun stopped(entry: ServerEntry, positionMillis: Long) {
        queue.trySend(Save(entry, positionMillis))
    }

    private suspend fun write(save: Save) {
        try {
            val entry = save.entry
            repo.save(entry.playlistId, entry.itemId, entry.title, save.positionMillis, entry.durationMillis)
        } catch (_: CancellationException) {
            currentCoroutineContext().ensureActive()
        } catch (_: Throwable) {
            // Best effort: playback never waits for or fails because of the resume store.
        }
    }

    private class Save(val entry: ServerEntry, val positionMillis: Long) {
        override fun toString(): String = "Save(<redacted>)"
    }
}
