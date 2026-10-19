package com.alicious.streambox.player

import com.alicious.streambox.subtitles.subtitleLabel
import com.alicious.streambox.subtitles.subtitleLanguageCode
import com.alicious.streambox.subtitles.uniqueLabels
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import platform.UIKit.UIView

/** Swift installs the VLC factory (all builds) before the first playback session is created. */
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
    private var terminalFailure = false
    private val stopCompletions = mutableListOf<() -> Unit>()
    private var lastUrl: String? = null
    private var lastUserAgent: String? = null
    private val _subtitleTracks = MutableStateFlow<List<SubtitleTrack>>(emptyList())
    override val subtitleTracks: StateFlow<List<SubtitleTrack>> = _subtitleTracks.asStateFlow()
    private val _selectedSubtitleId = MutableStateFlow<String?>(null)
    override val selectedSubtitleId: StateFlow<String?> = _selectedSubtitleId.asStateFlow()

    /**
     * Swift reports VLC's raw SPU arrays (`videoSubTitlesIndexes`/`Names`, `currentVideoSubTitleIndex`) when they change.
     * VLC's "Disable" entry (id -1) is not a track; a selected id of -1 means Off.
     */
    fun reportSubtitleTracks(ids: List<Long>, names: List<String>, selectedId: Long) {
        if (releasing || stopped) return
        val entries = ids.mapIndexed { i, id -> id to names.getOrNull(i) }.filter { it.first != DISABLED_VLC_SUBTITLE }
        val labels = uniqueLabels(entries.mapIndexed { i, (_, name) -> subtitleLabel(name, null, i + 1) })
        val tracks = entries.mapIndexed { i, (id, name) -> SubtitleTrack("$VLC_PREFIX$id", labels[i], subtitleLanguageCode(name)) }
        _subtitleTracks.value = tracks
        _selectedSubtitleId.value = "$VLC_PREFIX$selectedId".takeIf { selected -> tracks.any { it.id == selected } }
    }

    override fun selectSubtitle(id: String?) {
        if (releasing || stopped || terminalFailure) return
        val value = if (id == null) DISABLED_VLC_SUBTITLE else {
            if (_subtitleTracks.value.none { it.id == id }) return
            id.removePrefix(VLC_PREFIX).toLongOrNull() ?: return
        }
        command?.invoke("subtitle", null, null, value)
    }

    private fun clearSubtitles() {
        _subtitleTracks.value = emptyList()
        _selectedSubtitleId.value = null
    }

    fun reportState(value: String) {
        if (releasing || terminalFailure) return
        if (value == "timeout" || value == "error") {
            terminalFailure = true
            _state.value = PlaybackState.Error(if (value == "timeout") "Compatibility playback timeout" else "Compatibility playback failed")
            return
        }
        if ((value == "playing" || value == "buffering") && !wantsPlayback) {
            if (value == "playing") command?.invoke("pause", null, null, 0)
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
        if (releasing || stopped) return
        terminalFailure = false
        lastUrl = url; lastUserAgent = userAgent; wantsPlayback = true
        position = 0; duration = -1
        clearSubtitles()
        _state.value = PlaybackState.Buffering
        command?.invoke("load", url, userAgent, 0)
    }
    override fun play() { if (terminalFailure || releasing || stopped) return; wantsPlayback = true; command?.invoke("play", null, null, 0) }
    override fun pause() { if (terminalFailure || releasing || stopped) return; wantsPlayback = false; command?.invoke("pause", null, null, 0); _state.value = PlaybackState.Paused }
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
        clearSubtitles()
        if (command == null) reportStopped() else command?.invoke("release", null, null, 0)
    }

    /** Swift calls this only after receiving the native stopped event. */
    fun reportStopped() {
        if (stopped) return
        stopped = true
        command = null
        lastUrl = null; lastUserAgent = null
        clearSubtitles()
        if (!terminalFailure) _state.value = PlaybackState.Idle
        val callbacks = stopCompletions.toList(); stopCompletions.clear()
        callbacks.forEach { it() }
    }
}

private const val VLC_PREFIX = "vlc:"
private const val DISABLED_VLC_SUBTITLE = -1L
