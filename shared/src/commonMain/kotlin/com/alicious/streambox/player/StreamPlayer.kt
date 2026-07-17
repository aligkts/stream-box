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
}

expect class StreamPlayerFactory {
    fun create(): StreamPlayer
}
