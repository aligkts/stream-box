package com.alicious.streambox.player

/**
 * One playable media-server item. The caller builds [candidates] as `[direct, transcode]`; both carry the
 * access token, so they are never logged and are left out of [toString].
 */
data class ServerEntry(
    val playlistId: String,
    val itemId: String,
    val title: String,
    val startMillis: Long,
    val durationMillis: Long,
    val playSessionId: String,
    val candidates: List<String>,
) {
    override fun toString(): String =
        "ServerEntry(playlistId=$playlistId, itemId=$itemId, title=$title, startMillis=$startMillis, " +
            "durationMillis=$durationMillis, playSessionId=$playSessionId, candidates=${candidates.size})"
}

/**
 * Tells the media server what is playing. Calls are fire-and-forget: the implementation owns its scope,
 * makes the network calls there and drops failures silently.
 */
interface ServerProgressReporter {
    fun started(entry: ServerEntry, positionMillis: Long)
    fun progress(entry: ServerEntry, positionMillis: Long, paused: Boolean)
    fun stopped(entry: ServerEntry, positionMillis: Long)
}

internal const val SERVER_PROGRESS_INTERVAL_MILLIS = 10_000L

/**
 * The session's media-server queue and report bookkeeping. Owned by [PlaybackSession]; every reporter call
 * is guarded, so a failing reporter never touches playback. Reports carry the larger of the entry's duration
 * and [playerDuration], so a source that does not know the length (Xtream movies) still reports one.
 */
internal class ServerQueue(
    private val reporter: ServerProgressReporter?,
    private val playerDuration: () -> Long? = { null },
) {
    var entries: List<ServerEntry> = emptyList()
        private set
    var index: Int = -1
        private set
    val current: ServerEntry? get() = entries.getOrNull(index)
    val hasPrevious: Boolean get() = index > 0
    val hasNext: Boolean get() = index in 0 until entries.lastIndex

    /** True once the server was told playback started; progress and stop are only reported after it. */
    private var started = false
    private var lastPaused = false

    fun load(entries: List<ServerEntry>, index: Int) {
        this.entries = entries
        this.index = index
        started = false
        lastPaused = false
    }

    /** A player state after the resume seek: reports the start once, then play/pause changes. */
    fun onState(state: PlaybackState, positionMillis: () -> Long) {
        val entry = withDuration(current ?: return)
        when {
            !started && (state is PlaybackState.Playing || state == PlaybackState.Ready) -> {
                started = true
                lastPaused = false
                report { started(entry, positionMillis()) }
            }
            started && (state is PlaybackState.Playing || state == PlaybackState.Paused) -> {
                val paused = state == PlaybackState.Paused
                if (paused == lastPaused) return
                lastPaused = paused
                report { progress(entry, positionMillis(), paused) }
            }
        }
    }

    fun tick(positionMillis: Long, paused: Boolean) {
        val entry = withDuration(current ?: return)
        if (started) report { progress(entry, positionMillis, paused) }
    }

    /** The item is left (stop or other media): reports where it stopped and forgets the queue. */
    fun leave(positionMillis: () -> Long) {
        val entry = current
        if (entry != null && started) report { stopped(withDuration(entry), positionMillis()) }
        entries = emptyList()
        index = -1
        started = false
    }

    private fun withDuration(entry: ServerEntry): ServerEntry {
        val known = try {
            playerDuration() ?: 0
        } catch (_: Throwable) {
            0
        }
        return if (known > entry.durationMillis) entry.copy(durationMillis = known) else entry
    }

    private inline fun report(call: ServerProgressReporter.() -> Unit) {
        val target = reporter ?: return
        try {
            target.call()
        } catch (_: Throwable) {
            // Reports are best effort: nothing is logged (the entry holds the token) and playback goes on.
        }
    }
}
