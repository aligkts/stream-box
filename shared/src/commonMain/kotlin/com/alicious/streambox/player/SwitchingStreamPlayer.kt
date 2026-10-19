package com.alicious.streambox.player

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Manual engine switching with a stop barrier: no replacement starts before old audio stops. */
class SwitchingStreamPlayer internal constructor(
    private val nativeFactory: () -> StreamPlayer,
    private val compatibilityFactory: (() -> StreamPlayer)?,
    private val scope: CoroutineScope,
) : StreamPlayer {
    private val _state = MutableStateFlow<PlaybackState>(PlaybackState.Idle)
    override val state = _state.asStateFlow()
    private val _renderRevision = MutableStateFlow(0)
    override val renderRevision: StateFlow<Int> = _renderRevision.asStateFlow()
    private val _subtitleTracks = MutableStateFlow<List<SubtitleTrack>>(emptyList())
    override val subtitleTracks: StateFlow<List<SubtitleTrack>> = _subtitleTracks.asStateFlow()
    private val _selectedSubtitleId = MutableStateFlow<String?>(null)
    override val selectedSubtitleId: StateFlow<String?> = _selectedSubtitleId.asStateFlow()
    var renderPlayer: StreamPlayer = nativeFactory()
        private set
    override val compatibilityEngineAvailable get() = compatibilityFactory != null
    override var usingCompatibilityEngine = false
        private set
    private var subscription: Job? = null
    private var lastUrl: String? = null
    private var lastUserAgent: String? = null
    private var wantsPlayback = true
    private var muted = false
    private var released = false
    private var stopped = false
    private var stopping = false
    private data class Replacement(val player: StreamPlayer, val compatibility: Boolean)
    private var pending: Replacement? = null
    private val stopCompletions = mutableListOf<() -> Unit>()

    init { observeBackend() }

    private fun observeBackend() {
        val backend = renderPlayer
        val job = scope.launch(start = CoroutineStart.LAZY) {
            launch { backend.subtitleTracks.collect { _subtitleTracks.value = it } }
            launch { backend.selectedSubtitleId.collect { _selectedSubtitleId.value = it } }
            backend.state.collect { _state.value = it }
        }
        subscription = job
        job.start()
    }

    override fun setMedia(url: String, userAgent: String?) {
        if (released) return
        lastUrl = url; lastUserAgent = userAgent; wantsPlayback = true
        if (stopping || usingCompatibilityEngine) replaceBackend(nativeFactory(), false)
        else { renderPlayer.setMedia(url, userAgent); renderPlayer.setMuted(muted) }
    }

    override fun useCompatibilityEngine(): Boolean {
        if (released || lastUrl == null || compatibilityFactory == null) return false
        if (pending?.compatibility == true || (!stopping && usingCompatibilityEngine)) return true
        replaceBackend(compatibilityFactory.invoke(), true)
        return true
    }

    override fun useNativeEngine() {
        if (!released && pending?.compatibility != false && (stopping || usingCompatibilityEngine)) {
            replaceBackend(nativeFactory(), false)
        }
    }

    private fun replaceBackend(next: StreamPlayer, compatibility: Boolean) {
        pending?.player?.release() // pending players have never loaded media
        pending = Replacement(next, compatibility)
        _state.value = PlaybackState.Buffering
        if (stopping) return
        stopping = true
        subscription?.cancel()
        clearSubtitles()
        renderPlayer.releaseWhenStopped(::backendStopped)
    }

    /** The leaving engine's tracks and ids mean nothing to its replacement. */
    private fun clearSubtitles() {
        _subtitleTracks.value = emptyList()
        _selectedSubtitleId.value = null
    }

    private fun backendStopped() {
        stopping = false
        if (released) {
            pending?.player?.release(); pending = null
            stopped = true
            val callbacks = stopCompletions.toList(); stopCompletions.clear()
            callbacks.forEach { it() }
            return
        }
        val replacement = pending ?: return
        pending = null
        renderPlayer = replacement.player
        usingCompatibilityEngine = replacement.compatibility
        _renderRevision.value++
        // Set the requested state before load and again when ready (the relay handles late audio).
        renderPlayer.setMuted(muted)
        lastUrl?.let { renderPlayer.setMedia(it, lastUserAgent) }
        renderPlayer.setMuted(muted)
        if (!wantsPlayback) renderPlayer.pause()
        observeBackend()
    }

    override fun play() { wantsPlayback = true; if (!stopping && !released) renderPlayer.play() }
    override fun pause() { wantsPlayback = false; if (!stopping && !released) renderPlayer.pause() }
    override fun togglePlayPause() { if (state.value == PlaybackState.Playing) pause() else play() }
    override fun setMuted(muted: Boolean) { this.muted = muted; if (!stopping && !released) renderPlayer.setMuted(muted) }
    override fun isMuted() = muted
    override fun positionMillis() = if (stopping) 0 else renderPlayer.positionMillis()
    override fun durationMillis() = if (stopping) null else renderPlayer.durationMillis()
    override val externalVideoRouteActive get() = !stopping && renderPlayer.externalVideoRouteActive
    override val pictureInPictureActive get() = !stopping && renderPlayer.pictureInPictureActive
    override fun seekTo(millis: Long) { if (!stopping && !released) renderPlayer.seekTo(millis) }
    override fun selectSubtitle(id: String?) { if (!stopping && !released) renderPlayer.selectSubtitle(id) }
    override fun retry() { lastUrl?.let { setMedia(it, lastUserAgent) } }
    override fun release() = releaseWhenStopped {}
    override fun releaseWhenStopped(onStopped: () -> Unit) {
        if (stopped) { onStopped(); return }
        stopCompletions += onStopped
        if (released) return
        released = true; lastUrl = null; lastUserAgent = null
        subscription?.cancel()
        clearSubtitles()
        _state.value = PlaybackState.Idle
        if (!stopping) { stopping = true; renderPlayer.releaseWhenStopped(::backendStopped) }
    }
}
