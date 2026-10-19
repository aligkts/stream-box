package com.alicious.streambox.player

import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed interface PlaybackState {
    data object Idle : PlaybackState
    data object Buffering : PlaybackState
    data object Ready : PlaybackState
    data object Playing : PlaybackState
    data object Paused : PlaybackState
    data object Ended : PlaybackState
    data class Error(
        val message: String?,
        val kind: PlaybackErrorKind = PlaybackErrorKind.Unknown,
    ) : PlaybackState
}

private val fixedRenderRevision = MutableStateFlow(0).asStateFlow()
private val noSubtitleTracks = MutableStateFlow(emptyList<SubtitleTrack>()).asStateFlow()
private val noSubtitleSelection = MutableStateFlow<String?>(null).asStateFlow()

interface StreamPlayer {
    /** Changes when the underlying video renderer is replaced, independently of playback status. */
    val renderRevision: StateFlow<Int> get() = fixedRenderRevision
    val state: StateFlow<PlaybackState>
    fun setMedia(url: String, userAgent: String? = null)
    fun play()
    fun pause()
    fun togglePlayPause()
    fun setMuted(muted: Boolean)
    fun isMuted(): Boolean
    fun retry()
    fun release()

    /** Playback position of on-demand media; 0 for live streams or when unknown. */
    fun positionMillis(): Long = 0

    /** Length of on-demand media, or null for live streams or while unknown. */
    fun durationMillis(): Long? = null

    fun seekTo(millis: Long) = Unit

    /** Embedded subtitle tracks of the loaded media (never the external file); empty while unknown. */
    val subtitleTracks: StateFlow<List<SubtitleTrack>> get() = noSubtitleTracks

    /** The selected embedded track id, or null when embedded subtitles are off. */
    val selectedSubtitleId: StateFlow<String?> get() = noSubtitleSelection

    /** Selects an embedded track by id; null turns embedded subtitles off. */
    fun selectSubtitle(id: String?) = Unit

    /** True while video is routed to an external screen (AirPlay video); the compatibility engine cannot follow it. */
    val externalVideoRouteActive: Boolean get() = false

    /** True while this engine's picture is in system Picture in Picture; the compatibility engine cannot take it over. */
    val pictureInPictureActive: Boolean get() = false

    val compatibilityEngineAvailable: Boolean get() = false
    val usingCompatibilityEngine: Boolean get() = false
    fun useCompatibilityEngine(): Boolean = false
    fun useNativeEngine() = Unit

    /** Asynchronous backends acknowledge that audio has stopped before a replacement starts. */
    fun releaseWhenStopped(onStopped: () -> Unit) { release(); onStopped() }
}

expect class StreamPlayerFactory {
    fun create(): StreamPlayer
}
