package com.alicious.streambox.player

import com.alicious.streambox.analytics.Analytics
import com.alicious.streambox.analytics.AnalyticsEvents
import com.alicious.streambox.domain.model.Channel
import com.alicious.streambox.domain.repository.PlaylistRepository
import com.alicious.streambox.domain.repository.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Media sent by another app rather than picked from a playlist. The URL is never exposed. */
data class ExternalMedia(val title: String?)

enum class PlaybackSurface(val analyticsValue: String) {
    PHONE("phone"),
    CAR("car"),
}

/**
 * The single playback owner for the process. The phone player screen and the CarPlay scene
 * both drive this, so there is never more than one [StreamPlayer] alive.
 */
class PlaybackSession internal constructor(
    private val createPlayer: () -> StreamPlayer,
    private val repository: PlaylistRepository,
    private val settingsRepository: SettingsRepository,
    private val analytics: Analytics,
    private val scope: CoroutineScope,
) {
    constructor(
        playerFactory: StreamPlayerFactory,
        repository: PlaylistRepository,
        settingsRepository: SettingsRepository,
        analytics: Analytics,
        scope: CoroutineScope,
    ) : this({ playerFactory.create() }, repository, settingsRepository, analytics, scope)

    private val _state = MutableStateFlow<PlaybackState>(PlaybackState.Idle)
    val state: StateFlow<PlaybackState> = _state.asStateFlow()

    private val _current = MutableStateFlow<Channel?>(null)
    val current: StateFlow<Channel?> = _current.asStateFlow()

    private val _external = MutableStateFlow<ExternalMedia?>(null)
    val external: StateFlow<ExternalMedia?> = _external.asStateFlow()

    private val _hasPrevious = MutableStateFlow(false)
    val hasPrevious: StateFlow<Boolean> = _hasPrevious.asStateFlow()

    private val _hasNext = MutableStateFlow(false)
    val hasNext: StateFlow<Boolean> = _hasNext.asStateFlow()

    private val _carConnected = MutableStateFlow(false)
    val carConnectedState: StateFlow<Boolean> = _carConnected.asStateFlow()

    /** True while a CarPlay scene is connected; keeps playback alive when the phone player closes. */
    var carConnected: Boolean
        get() = _carConnected.value
        set(value) {
            _carConnected.value = value
        }

    private var activePlayer: StreamPlayer? = null
    private var stateJob: Job? = null
    private var playJob: Job? = null

    private var queue: List<String> = emptyList()
    private var index: Int = -1
    private var surface: PlaybackSurface = PlaybackSurface.PHONE
    private var successTracked = false
    private var failureTracked = false
    private var watchedMarked = false
    private var onExternalPlaying: (() -> Unit)? = null

    /** Created on first use and re-created after [stop], because releasing a player is final. */
    val player: StreamPlayer
        get() = activePlayer ?: createPlayer().also { created ->
            activePlayer = created
            stateJob = scope.launch { created.state.collect(::onPlayerState) }
        }

    fun play(channelId: String, queue: List<String>, surface: PlaybackSurface) {
        playJob?.cancel()
        playJob = scope.launch {
            val channel = repository.getChannel(channelId) ?: return@launch
            val position = queue.indexOf(channelId)
            this@PlaybackSession.queue = if (position >= 0) queue else listOf(channelId)
            index = maxOf(position, 0)
            this@PlaybackSession.surface = surface
            start(channel)
        }
    }

    /**
     * Plays media that is not a channel (a cast from another app). It has no queue and is
     * not added to recently watched. [onFirstPlaying] fires once, when it actually starts.
     */
    fun playExternal(title: String?, url: String, onFirstPlaying: () -> Unit = {}) {
        playJob?.cancel()
        playJob = scope.launch {
            queue = emptyList()
            index = -1
            resetTracking()
            onExternalPlaying = onFirstPlaying
            _current.value = null
            _external.value = ExternalMedia(title)
            _hasPrevious.value = false
            _hasNext.value = false
            val settingsUa = settingsRepository.getDefaultUserAgent().trim().takeIf { it.isNotEmpty() }
            val active = player
            val keepMuted = active.isMuted()
            active.setMedia(url = url, userAgent = settingsUa)
            if (keepMuted) active.setMuted(true)
        }
    }

    fun next() = step(+1)

    fun previous() = step(-1)

    fun togglePlayPause() {
        activePlayer?.togglePlayPause()
    }

    fun pause() {
        activePlayer?.pause()
    }

    fun resume() {
        activePlayer?.play()
    }

    fun retry() {
        val active = activePlayer ?: return
        resetTracking()
        analytics.track(AnalyticsEvents.CHANNEL_PLAY_STARTED, surfaceParams())
        active.retry()
    }

    fun stop() {
        playJob?.cancel()
        stateJob?.cancel()
        activePlayer?.release()
        activePlayer = null
        queue = emptyList()
        index = -1
        _current.value = null
        _external.value = null
        onExternalPlaying = null
        _hasPrevious.value = false
        _hasNext.value = false
        _state.value = PlaybackState.Idle
    }

    /** The phone player screen went away; playback only survives if a car is showing it. */
    fun onPhonePlayerClosed() {
        if (!carConnected) stop()
    }

    private fun step(delta: Int) {
        val target = queue.getOrNull(index + delta) ?: return
        val targetIndex = index + delta
        playJob?.cancel()
        playJob = scope.launch {
            val channel = repository.getChannel(target) ?: return@launch
            index = targetIndex
            start(channel)
        }
    }

    private suspend fun start(channel: Channel) {
        resetTracking()
        _external.value = null
        onExternalPlaying = null
        _current.value = channel
        _hasPrevious.value = index > 0
        _hasNext.value = index < queue.lastIndex
        analytics.track(AnalyticsEvents.CHANNEL_PLAY_STARTED, surfaceParams())

        val playlistUa = repository.getPlaylist(channel.playlistId)?.userAgent?.trim()?.takeIf { it.isNotEmpty() }
        val settingsUa = settingsRepository.getDefaultUserAgent().trim().takeIf { it.isNotEmpty() }
        val active = player
        val keepMuted = active.isMuted()
        active.setMedia(url = channel.streamUrl, userAgent = playlistUa ?: settingsUa)
        if (keepMuted) active.setMuted(true)
    }

    private fun onPlayerState(state: PlaybackState) {
        _state.value = state
        if (_external.value != null) {
            onExternalState(state)
            return
        }
        when (state) {
            is PlaybackState.Playing, PlaybackState.Ready -> {
                if (!successTracked) {
                    successTracked = true
                    analytics.track(AnalyticsEvents.CHANNEL_PLAY_SUCCEEDED, surfaceParams())
                }
                if (state is PlaybackState.Playing && !watchedMarked) {
                    watchedMarked = true
                    val channelId = _current.value?.id ?: return
                    scope.launch { repository.markWatched(channelId) }
                }
            }
            is PlaybackState.Error -> {
                if (!failureTracked) {
                    failureTracked = true
                    analytics.track(
                        AnalyticsEvents.CHANNEL_PLAY_FAILED,
                        surfaceParams() + (AnalyticsEvents.PARAM_ERROR to "playback"),
                    )
                }
            }
            else -> Unit
        }
    }

    private fun onExternalState(state: PlaybackState) {
        when (state) {
            is PlaybackState.Playing, PlaybackState.Ready -> {
                if (!successTracked) {
                    successTracked = true
                    analytics.track(AnalyticsEvents.CAST_PLAY_SUCCEEDED)
                }
                if (state is PlaybackState.Playing) {
                    onExternalPlaying?.invoke()
                    onExternalPlaying = null
                }
            }
            is PlaybackState.Error -> {
                if (!failureTracked) {
                    failureTracked = true
                    analytics.track(AnalyticsEvents.CAST_PLAY_FAILED)
                }
            }
            else -> Unit
        }
    }

    private fun resetTracking() {
        successTracked = false
        failureTracked = false
        watchedMarked = false
    }

    private fun surfaceParams() = mapOf(AnalyticsEvents.PARAM_SURFACE to surface.analyticsValue)
}
