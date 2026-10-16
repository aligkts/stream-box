package com.alicious.streambox.player

import com.alicious.streambox.analytics.Analytics
import com.alicious.streambox.analytics.AnalyticsEvents
import com.alicious.streambox.domain.model.Channel
import com.alicious.streambox.domain.repository.LocalVideoRepository
import com.alicious.streambox.domain.repository.PlaylistRepository
import com.alicious.streambox.domain.repository.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Media that is not a channel: a cast from another app, or one of the user's own videos
 * ([localVideoId] set). The URL is never exposed.
 */
data class ExternalMedia(val title: String?, val localVideoId: String? = null)

/** Where to start one of the user's videos: the saved spot, unless it was barely started or nearly done. */
internal fun resumeFrom(positionMillis: Long, durationMillis: Long): Long =
    if (positionMillis < 5_000 || (durationMillis > 0 && positionMillis > durationMillis - 15_000)) 0 else positionMillis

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
    private val localVideos: LocalVideoRepository? = null,
    /** Resolves a stored video file name to a playable URL; null when the file is gone. */
    private val localVideoUrl: (String) -> String? = { null },
    private val positionSaveIntervalMillis: Long = 5_000,
) {
    constructor(
        playerFactory: StreamPlayerFactory,
        repository: PlaylistRepository,
        settingsRepository: SettingsRepository,
        analytics: Analytics,
        scope: CoroutineScope,
        localVideos: LocalVideoRepository,
        localVideoUrl: (String) -> String?,
    ) : this({ playerFactory.create() }, repository, settingsRepository, analytics, scope, localVideos, localVideoUrl)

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
    private var pendingSeekMillis = 0L
    private var positionJob: Job? = null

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
            leaveLocalVideo()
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

    /** Plays one of the user's own videos, resuming where it was left. */
    fun playLocalVideo(id: String, surface: PlaybackSurface) {
        playJob?.cancel()
        playJob = scope.launch {
            val video = localVideos?.get(id) ?: return@launch
            val url = localVideoUrl(video.fileName) ?: return@launch
            leaveLocalVideo()
            queue = emptyList()
            index = -1
            this@PlaybackSession.surface = surface
            resetTracking()
            onExternalPlaying = null
            _current.value = null
            _external.value = ExternalMedia(video.title, localVideoId = video.id)
            _hasPrevious.value = false
            _hasNext.value = false
            pendingSeekMillis = resumeFrom(video.positionMillis, video.durationMillis)
            val active = player
            val keepMuted = active.isMuted()
            active.setMedia(url = url, userAgent = null)
            if (keepMuted) active.setMuted(true)
            positionJob = scope.launch {
                while (true) {
                    delay(positionSaveIntervalMillis)
                    saveLocalPosition()
                }
            }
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
        val leaving = localVideoProgress()
        positionJob?.cancel()
        positionJob = null
        if (leaving != null) scope.launch { localVideos?.savePosition(leaving.first, leaving.second) }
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

    /**
     * The phone player screen went away. Playback keeps going (the mini player on the list screens
     * shows it and can stop it), whether or not a car is connected.
     */
    fun onPhonePlayerClosed() = Unit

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
        leaveLocalVideo()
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
        if (_external.value?.localVideoId != null) {
            if ((state is PlaybackState.Playing || state == PlaybackState.Ready) && pendingSeekMillis > 0) {
                activePlayer?.seekTo(pendingSeekMillis)
                pendingSeekMillis = 0
            }
            return // own videos are not casts: no quota, no cast analytics
        }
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

    /** (video id, position) while one of the user's videos is loaded. */
    private fun localVideoProgress(): Pair<String, Long>? {
        val id = _external.value?.localVideoId ?: return null
        // Before the resume seek has happened the player still reports 0.
        if (pendingSeekMillis > 0) return null
        return id to (activePlayer?.positionMillis() ?: return null)
    }

    private suspend fun saveLocalPosition() {
        val (id, position) = localVideoProgress() ?: return
        localVideos?.savePosition(id, position)
    }

    /** Saves where the current video stopped before something else is loaded. */
    private suspend fun leaveLocalVideo() {
        positionJob?.cancel()
        positionJob = null
        saveLocalPosition()
        pendingSeekMillis = 0
    }

    private fun resetTracking() {
        successTracked = false
        failureTracked = false
        watchedMarked = false
    }

    private fun surfaceParams() = mapOf(AnalyticsEvents.PARAM_SURFACE to surface.analyticsValue)
}
