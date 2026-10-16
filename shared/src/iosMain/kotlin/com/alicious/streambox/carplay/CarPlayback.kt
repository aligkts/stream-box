package com.alicious.streambox.carplay

import com.alicious.streambox.domain.repository.PlaylistRepository
import com.alicious.streambox.player.PlaybackSession
import com.alicious.streambox.player.PlaybackState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * What the car's Now Playing surface needs, flattened for Swift.
 * [state] is "idle", "buffering", "playing", "paused" or "error". Stream URLs are never exposed.
 */
data class CarNowPlaying(
    val state: String,
    val channelId: String?,
    val title: String?,
    val subtitle: String?,
    val logoUrl: String?,
    val hasPrevious: Boolean,
    val hasNext: Boolean,
    val isExternal: Boolean,
    /** One of the user's own videos (a kind of external media, but not a cast). */
    val isLocalVideo: Boolean = false,
)

class CarPlayback(
    private val session: PlaybackSession,
    private val repository: PlaylistRepository,
    private val scope: CoroutineScope,
) {
    fun observe(onChange: (CarNowPlaying) -> Unit): Cancellable {
        val job = scope.launch {
            combine(
                session.state,
                session.current,
                session.external,
                session.hasPrevious,
                session.hasNext,
            ) { state, channel, external, hasPrevious, hasNext ->
                CarNowPlaying(
                    state = when (state) {
                        is PlaybackState.Idle -> if (channel == null && external == null) "idle" else "buffering"
                        is PlaybackState.Buffering -> "buffering"
                        is PlaybackState.Playing, PlaybackState.Ready -> "playing"
                        is PlaybackState.Paused, PlaybackState.Ended -> "paused"
                        is PlaybackState.Error -> "error"
                    },
                    channelId = channel?.id,
                    title = channel?.name ?: external?.title,
                    subtitle = channel?.let { repository.getPlaylist(it.playlistId)?.name },
                    logoUrl = channel?.logoUrl,
                    hasPrevious = hasPrevious,
                    hasNext = hasNext,
                    isExternal = external != null,
                    isLocalVideo = external?.localVideoId != null,
                )
            }.distinctUntilChanged().collect { onChange(it) }
        }
        return Cancellable { job.cancel() }
    }
}
