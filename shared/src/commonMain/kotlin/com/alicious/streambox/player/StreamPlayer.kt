package com.alicious.streambox.player

import kotlinx.coroutines.flow.StateFlow

sealed interface PlaybackState {
    data object Idle : PlaybackState
    data object Buffering : PlaybackState
    data object Ready : PlaybackState
    data object Playing : PlaybackState
    data object Paused : PlaybackState
    data object Ended : PlaybackState
    data class Error(val message: String?) : PlaybackState
}

interface StreamPlayer {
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
