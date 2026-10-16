package com.alicious.streambox.player

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import platform.UIKit.UIView

/** Swift installs the Debug-only VLC factory before the first playback session is created. */
object IosCompatibilityPlayback {
    var createPlayer: (() -> IosCompatibilityPlayer)? = null
}

/** Native view plus a command bridge; Swift never needs to implement a Kotlin StateFlow. */
class IosCompatibilityPlayer(val videoView: UIView) : StreamPlayer {
    private val _state = MutableStateFlow<PlaybackState>(PlaybackState.Idle)
    override val state = _state.asStateFlow()
    var command: ((String, String?, String?, Long) -> Unit)? = null
    var position: Long = 0
    var duration: Long = -1
    private var muted = false
    private var wantsPlayback = true
    private var releasing = false
    private var stopped = false
    private val stopCompletions = mutableListOf<() -> Unit>()
    private var lastUrl: String? = null
    private var lastUserAgent: String? = null

    fun reportState(value: String) {
        if (releasing) return
        if (value == "playing" && !wantsPlayback) {
            command?.invoke("pause", null, null, 0)
            _state.value = PlaybackState.Paused
            return
        }
        if (value == "playing") command?.invoke("mute", null, null, if (muted) 1 else 0)
        _state.value = when (value) {
            "playing" -> PlaybackState.Playing
            "paused" -> PlaybackState.Paused
            "buffering" -> PlaybackState.Buffering
            "ended" -> PlaybackState.Ended
            "error" -> PlaybackState.Error("Compatibility playback failed")
            else -> PlaybackState.Idle
        }
    }
    override fun setMedia(url: String, userAgent: String?) {
        lastUrl = url; lastUserAgent = userAgent; wantsPlayback = true
        position = 0; duration = -1
        _state.value = PlaybackState.Buffering
        command?.invoke("load", url, userAgent, 0)
    }
    override fun play() { wantsPlayback = true; command?.invoke("play", null, null, 0) }
    override fun pause() { wantsPlayback = false; command?.invoke("pause", null, null, 0); _state.value = PlaybackState.Paused }
    override fun togglePlayPause() { if (state.value == PlaybackState.Playing) pause() else play() }
    override fun setMuted(muted: Boolean) { this.muted = muted; command?.invoke("mute", null, null, if (muted) 1 else 0) }
    override fun isMuted() = muted
    override fun positionMillis() = position
    override fun durationMillis() = duration.takeIf { it > 0 }
    override fun seekTo(millis: Long) { command?.invoke("seek", null, null, millis) }
    override fun retry() { lastUrl?.let { setMedia(it, lastUserAgent) } }
    override fun release() = releaseWhenStopped {}
    override fun releaseWhenStopped(onStopped: () -> Unit) {
        if (stopped) { onStopped(); return }
        stopCompletions += onStopped
        if (releasing) return
        releasing = true
        if (command == null) reportStopped() else command?.invoke("release", null, null, 0)
    }

    /** Swift calls this only after receiving the native stopped event. */
    fun reportStopped() {
        if (stopped) return
        stopped = true
        command = null
        lastUrl = null; lastUserAgent = null
        _state.value = PlaybackState.Idle
        val callbacks = stopCompletions.toList(); stopCompletions.clear()
        callbacks.forEach { it() }
    }
}
