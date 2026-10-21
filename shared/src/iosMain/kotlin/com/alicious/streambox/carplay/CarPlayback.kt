package com.alicious.streambox.carplay

import com.alicious.streambox.domain.repository.PlaylistRepository
import com.alicious.streambox.player.PlaybackSession
import com.alicious.streambox.player.PlaybackState
import com.alicious.streambox.player.SubtitleTrack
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
    /** One of the user's own videos or a media-server item (external media, but not a cast). */
    val isLocalVideo: Boolean = false,
    val isBrowser: Boolean = false,
    val renderRevision: Int = 0,
    val compatibilityAvailable: Boolean = false,
    val usingCompatibility: Boolean = false,
)

/**
 * Subtitle state for the car window: the offered tracks, the selected id (null is Off) and the current
 * line of the user's own subtitle file ([cue], null when nothing shows). Embedded tracks draw in the video.
 */
data class CarSubtitles(
    val tracks: List<SubtitleTrack>,
    val selectedId: String?,
    val cue: String?,
    val live: Boolean = false,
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
                combine(session.hasPrevious, session.hasNext) { previous, next -> previous to next },
                session.renderRevision,
            ) { state, channel, external, queue, revision ->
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
                    hasPrevious = queue.first,
                    hasNext = queue.second,
                    isExternal = external != null,
                    isBrowser = external?.isBrowser == true,
                    isLocalVideo = external?.localVideoId != null || external?.serverItemId != null,
                    renderRevision = revision,
                    compatibilityAvailable = session.compatibilityEngineAvailable,
                    usingCompatibility = session.usingCompatibilityEngine,
                )
            }.distinctUntilChanged().collect { onChange(it) }
        }
        return Cancellable { job.cancel() }
    }

    /** Kept apart from [observe] so a cue change never re-runs the Now Playing logic. */
    fun observeSubtitles(onChange: (CarSubtitles) -> Unit): Cancellable {
        val job = scope.launch {
            combine(session.subtitleTracks, session.selectedSubtitleId, session.subtitleCue, session.liveCaptionState) { tracks, selected, cue, live ->
                CarSubtitles(tracks, selected, cue, live.active)
            }.distinctUntilChanged().collect { onChange(it) }
        }
        return Cancellable { job.cancel() }
    }
}
