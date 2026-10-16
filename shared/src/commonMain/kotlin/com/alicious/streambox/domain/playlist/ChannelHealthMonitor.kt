package com.alicious.streambox.domain.playlist

import com.alicious.streambox.player.PlaybackSession
import com.alicious.streambox.player.PlaybackState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/** Starts background checks on request and marks channels available when they play. */
class ChannelHealthMonitor(
    private val checker: ChannelHealthChecker,
    session: PlaybackSession,
    private val scope: CoroutineScope,
) {
    init {
        scope.launch {
            combine(session.current, session.state) { channel, state ->
                channel?.id?.takeIf { state is PlaybackState.Playing }
            }.distinctUntilChanged().collect { id ->
                if (id != null) checker.markAvailable(id)
            }
        }
    }

    fun requestCheck() {
        scope.launch { checker.checkAll() }
    }
}
