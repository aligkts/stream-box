package com.alicious.streambox.player

import com.alicious.streambox.analytics.Analytics
import com.alicious.streambox.analytics.AnalyticsEvents
import com.alicious.streambox.domain.model.Channel
import com.alicious.streambox.domain.repository.ChannelHealthRepository
import com.alicious.streambox.domain.repository.LocalVideoRepository
import com.alicious.streambox.domain.repository.PlaylistRepository
import com.alicious.streambox.domain.repository.SettingsRepository
import com.alicious.streambox.subtitles.SubtitleCues
import com.alicious.streambox.subtitles.parseSubtitles
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Media that is not a channel: a cast from another app, one of the user's own videos ([localVideoId] set),
 * or a media-server item ([serverItemId] set). The URL is never exposed.
 */
data class ExternalMedia(val title: String?, val localVideoId: String? = null, val serverItemId: String? = null, val isBrowser: Boolean = false)

/** Where to start one of the user's videos: the saved spot, unless it was barely started or nearly done. */
internal fun resumeFrom(positionMillis: Long, durationMillis: Long): Long =
    if (positionMillis < 5_000 || (durationMillis > 0 && positionMillis > durationMillis - 15_000)) 0 else positionMillis

data class SleepTimerState(val minutes: Int? = null, val remainingSeconds: Int = 0)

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
    /** Skips same-name channels whose last health check failed; null skips nothing. */
    private val health: ChannelHealthRepository? = null,
    /** Reads a stored subtitle file (by file name) as text; null when it is gone or unreadable. */
    private val localSubtitleText: (String) -> String? = { null },
    /** Where subtitle files are read and parsed, so a large file never blocks the main thread. */
    private val subtitleDispatcher: CoroutineDispatcher = Dispatchers.Default,
    /** Tells media servers what plays; null reports nothing. */
    serverProgress: ServerProgressReporter? = null,
) {
    constructor(
        playerFactory: StreamPlayerFactory,
        repository: PlaylistRepository,
        settingsRepository: SettingsRepository,
        analytics: Analytics,
        scope: CoroutineScope,
        localVideos: LocalVideoRepository,
        localVideoUrl: (String) -> String?,
        health: ChannelHealthRepository,
        localSubtitleText: (String) -> String? = { null },
        serverProgress: ServerProgressReporter? = null,
    ) : this(
        { playerFactory.create() }, repository, settingsRepository, analytics, scope, localVideos, localVideoUrl,
        health = health, localSubtitleText = localSubtitleText, serverProgress = serverProgress,
    )

    private val _state = MutableStateFlow<PlaybackState>(PlaybackState.Idle)
    val state: StateFlow<PlaybackState> = _state.asStateFlow()

    private val _busy = MutableStateFlow(false)
    /**
     * True from the moment a play request is made (before its job runs, so before the player's first
     * request) until the session is idle again: [stop], or a request that loaded nothing.
     */
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    /** Idle for background work such as the Xtream health check: nothing requested and nothing playing. */
    val playbackIdle: Flow<Boolean> = combine(_busy, _state) { busy, state -> !busy && state == PlaybackState.Idle }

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
            if (value != _carConnected.value) {
                stopLiveCaptions()
                activePlayer?.useNativeEngine()
                autoCompatibilityCandidate = NO_AUTO_COMPATIBILITY // one fresh automatic attempt per connection change
            }
            if (!value) watchOnPhone = false
            _carConnected.value = value
        }

    /**
     * True while a car is connected and the user chose to watch on the phone. The compatibility
     * picture belongs to the car, so automatic engine switches are not made then.
     */
    var watchOnPhone: Boolean = false
        set(value) {
            field = value && _carConnected.value
            if (!field && carConnected && !carVideoAllowedForCaptions) stopLiveCaptions()
        }

    var carVideoAllowedForCaptions: Boolean = false
        set(value) {
            field = value
            if (!value && carConnected && !watchOnPhone) stopLiveCaptions()
        }

    private val _sleepTimer = MutableStateFlow(SleepTimerState())
    val sleepTimer: StateFlow<SleepTimerState> = _sleepTimer.asStateFlow()
    private var sleepJob: Job? = null
    private val backupStreams = BackupStreams(settingsRepository)
    private var streamCandidates = emptyList<String>()
    private var candidateIndex = 0
    /** Bumped whenever [streamCandidates] is reset, so a late automatic-candidate lookup cannot append to newer media. */
    private var candidateGeneration = 0
    /** True from a channel start until its automatic same-name candidates are appended. */
    private var autoLookupPending = false
    /** An error that ran out of candidates while [autoLookupPending]: resolved when the lookup finishes. */
    private var heldError: PlaybackState.Error? = null
    /** The candidate on which the compatibility engine was already tried automatically. */
    private var autoCompatibilityCandidate = NO_AUTO_COMPATIBILITY
    /** False from a new play request until its media is handed to the player: errors of the old media are only shown. */
    private var recoveryArmed = false
    private var streamUserAgent: String? = null
    private var playbackRequested = true

    /** Session-owned so leaving the phone player does not cancel the timer. */
    fun setSleepTimer(minutes: Int?) {
        sleepJob?.cancel()
        _sleepTimer.value = SleepTimerState()
        if (minutes == null || minutes <= 0) return
        _sleepTimer.value = SleepTimerState(minutes, minutes * 60)
        sleepJob = scope.launch {
            var seconds = minutes * 60
            while (seconds > 0) {
                delay(1_000)
                seconds--
                _sleepTimer.value = SleepTimerState(minutes, seconds)
            }
            pause()
            _sleepTimer.value = SleepTimerState()
        }
    }

    private var activePlayer: StreamPlayer? = null
    /** Renderers inspect the current backend without creating a player after Stop or load failure. */
    internal val activePlayerOrNull: StreamPlayer? get() = activePlayer
    private var stopBarrier: CompletableDeferred<Unit>? = null
    private var stateJob: Job? = null
    private var renderJob: Job? = null
    private val _renderRevision = MutableStateFlow(0)
    val renderRevision = _renderRevision.asStateFlow()
    val compatibilityEngineAvailable: Boolean get() = activePlayer?.compatibilityEngineAvailable == true
    val usingCompatibilityEngine: Boolean get() = activePlayer?.usingCompatibilityEngine == true
    private var playJob: Job? = null

    private var queue: List<String> = emptyList()
    private var index: Int = -1
    private var surface: PlaybackSurface = PlaybackSurface.PHONE
    /** Where the current playback was started from; read by tests. */
    internal val playbackSurface: PlaybackSurface get() = surface
    private var successTracked = false
    private var failureTracked = false
    private var watchedMarked = false
    private var onExternalPlaying: (() -> Unit)? = null
    private var pendingSeekMillis = 0L
    /** The last position of the current local video known to be good (the resume spot or the last periodic save). */
    private var savedLocalPositionMillis = 0L
    private var positionJob: Job? = null
    private val server = ServerQueue(serverProgress) { activePlayer?.durationMillis() }

    /** The media-server or Xtream source whose item is loaded; null when none is. Read-only: removing a source checks it. */
    val currentServerPlaylistId: String? get() = server.current?.playlistId

    private val _subtitleTracks = MutableStateFlow<List<SubtitleTrack>>(emptyList())
    /** The engine's embedded tracks, then the external file (when one is loaded). */
    val subtitleTracks: StateFlow<List<SubtitleTrack>> = _subtitleTracks.asStateFlow()
    private val _selectedSubtitleId = MutableStateFlow<String?>(null)
    /** The selected track id ([EXTERNAL_SUBTITLE_ID] for the file); null is Off. */
    val selectedSubtitleId: StateFlow<String?> = _selectedSubtitleId.asStateFlow()
    private val _subtitleCue = MutableStateFlow<String?>(null)
    /** The external file's text at the current position, for the overlay; null when nothing shows. */
    val subtitleCue: StateFlow<String?> = _subtitleCue.asStateFlow()
    /** The user's choice for the current media; null follows the engine default. Survives engine, backup and Retry. */
    private var subtitleIntent: SubtitleIntent? = null
    private val liveCaptions = LiveCaptionController(onChanged = ::updateCue)
    val liveCaptionState get() = liveCaptions.state
    val canStartLiveCaptions: Boolean get() = LiveCaptionPlatform.isSupported &&
        _external.value?.localVideoId != null && !usingCompatibilityEngine && _state.value == PlaybackState.Playing &&
        (!carConnected || watchOnPhone || carVideoAllowedForCaptions)

    fun startLiveCaptions(locale: String): Boolean {
        if (!canStartLiveCaptions) return liveCaptions.start(locale, false)
        selectSubtitle(null)
        return liveCaptions.start(locale, true)
    }
    fun stopLiveCaptions() = liveCaptions.stop()
    fun reportLiveCaptions(token: String, status: LiveCaptionStatus, text: String?) = liveCaptions.report(token, status, text)
    fun seekWithCaptionsReset(millis: Long) { stopLiveCaptions(); activePlayer?.seekTo(millis) }
    private var externalCues: SubtitleCues? = null
    /** Bumped on every subtitle reset, so a late [reloadExternalSubtitles] cannot apply to newer media. */
    private var subtitleGeneration = 0
    private var subtitleJob: Job? = null
    private var cueJob: Job? = null
    /**
     * The last selection asked of the engine for one track list, and how often. An engine may apply its own
     * default once after reporting tracks, so a request is repeated once; an engine that keeps overriding it
     * is not asked again (no select/report ping-pong).
     */
    private var lastSubtitleRequest: Pair<List<SubtitleTrack>, String?>? = null
    private var subtitleRequestCount = 0

    /** Created on first use and re-created after [stop], because releasing a player is final. */
    val player: StreamPlayer
        get() = activePlayer ?: createPlayer().also { created ->
            activePlayer = created
            stateJob = scope.launch { created.state.collect(::onPlayerState) }
            renderJob = scope.launch { created.renderRevision.collect { stopLiveCaptions(); _renderRevision.value++ } }
            subtitleJob = scope.launch {
                launch { created.subtitleTracks.collect { syncSubtitles() } }
                created.selectedSubtitleId.collect { syncSubtitles() }
            }
        }

    fun play(channelId: String, queue: List<String>, surface: PlaybackSurface) = playChannel(channelId, queue, surface, keepSubtitles = false)

    /** [keepSubtitles] is for Retry: the same media keeps the user's subtitle choice. */
    private fun playChannel(channelId: String, queue: List<String>, surface: PlaybackSurface, keepSubtitles: Boolean) {
        if (!keepSubtitles) resetSubtitles()
        resetCandidates()
        recoveryArmed = false
        autoCompatibilityCandidate = NO_AUTO_COMPATIBILITY
        playbackRequested = true
        _busy.value = true
        playJob?.cancel()
        playJob = scope.launch {
            stopBarrier?.await()
            val channel = repository.getChannel(channelId) ?: return@launch settleIfNothingLoaded()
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
        startExternal(title, url, false, onFirstPlaying)
    }

    /** Browser-selected media is not an incoming DLNA cast. No quota, page metadata or analytics. */
    fun playBrowser(url: String, surface: PlaybackSurface) {
        val safe = com.alicious.streambox.domain.browser.normalizeBrowserUrl(url) ?: return
        this.surface = surface
        startExternal("Browser video", safe, true) {}
    }

    private fun startExternal(title: String?, url: String, browser: Boolean, onFirstPlaying: () -> Unit) {
        resetSubtitles()
        resetCandidates()
        recoveryArmed = false
        playbackRequested = true
        _busy.value = true
        playJob?.cancel()
        playJob = scope.launch {
            stopBarrier?.await()
            leaveLocalVideo()
            resetSubtitles() // a reload may have finished for the old video while this request waited
            resetCandidates()
            candidateIndex = 0
            autoCompatibilityCandidate = NO_AUTO_COMPATIBILITY
            queue = emptyList()
            index = -1
            resetTracking()
            onExternalPlaying = onFirstPlaying
            _current.value = null
            _external.value = ExternalMedia(title, isBrowser = browser)
            _hasPrevious.value = false
            _hasNext.value = false
            val settingsUa = settingsRepository.getDefaultUserAgent().trim().takeIf { it.isNotEmpty() }
            val active = player
            val keepMuted = active.isMuted()
            recoveryArmed = true
            active.setMedia(url = url, userAgent = settingsUa)
            if (keepMuted) active.setMuted(true)
            if (!playbackRequested) active.pause()
        }
    }

    /** Plays one of the user's own videos, resuming where it was left. */
    fun playLocalVideo(id: String, surface: PlaybackSurface) {
        resetSubtitles()
        resetCandidates()
        recoveryArmed = false
        playbackRequested = true
        _busy.value = true
        playJob?.cancel()
        playJob = scope.launch {
            stopBarrier?.await()
            val restartFromBeginning = _external.value?.localVideoId == id && isLocalVideoFinished()
            val video = localVideos?.get(id)
            val url = video?.let { localVideoUrl(it.fileName) }
            if (video == null || url == null) {
                stop()
                _external.value = ExternalMedia(video?.title ?: "Local video", localVideoId = id)
                _state.value = PlaybackState.Error("Video unavailable. Import it again from Files or Photos.")
                return@launch
            }
            leaveLocalVideo()
            resetSubtitles() // a reload may have finished for the old video while this request waited
            resetCandidates()
            candidateIndex = 0
            autoCompatibilityCandidate = NO_AUTO_COMPATIBILITY
            queue = emptyList()
            index = -1
            this@PlaybackSession.surface = surface
            resetTracking()
            onExternalPlaying = null
            _current.value = null
            _external.value = ExternalMedia(video.title, localVideoId = video.id)
            _hasPrevious.value = false
            _hasNext.value = false
            pendingSeekMillis = if (restartFromBeginning) 0 else resumeFrom(video.positionMillis, video.durationMillis)
            savedLocalPositionMillis = pendingSeekMillis
            val active = player
            // Before the media loads, so the engine's default embedded track is turned off from the start.
            loadExternalSubtitles(video.subtitleFileName)
            val keepMuted = active.isMuted()
            recoveryArmed = true
            active.setMedia(url = url, userAgent = null)
            if (keepMuted) active.setMuted(true)
            if (!playbackRequested) active.pause()
            positionJob = scope.launch {
                while (true) {
                    delay(positionSaveIntervalMillis)
                    saveLocalPosition()
                }
            }
        }
    }

    /**
     * Plays [entries]`[index]` from a media server, resuming at the server's position. Next and previous move
     * through [entries]; the direct stream falls back to the transcode stream.
     */
    fun playServerItem(entries: List<ServerEntry>, index: Int, surface: PlaybackSurface) {
        val entry = entries.getOrNull(index)?.takeIf { it.candidates.isNotEmpty() } ?: return
        resetSubtitles()
        resetCandidates()
        recoveryArmed = false
        playbackRequested = true
        _busy.value = true
        playJob?.cancel()
        playJob = scope.launch {
            stopBarrier?.await()
            // The list may still hold the old resume spot of an item that just played to its end.
            val restartFromBeginning = currentServerPlaylistId == entry.playlistId &&
                _external.value?.serverItemId == entry.itemId && isLocalVideoFinished()
            leaveLocalVideo()
            resetSubtitles() // a reload may have finished for the old video while this request waited
            resetCandidates()
            autoCompatibilityCandidate = NO_AUTO_COMPATIBILITY
            queue = emptyList()
            this@PlaybackSession.index = -1
            this@PlaybackSession.surface = surface
            resetTracking()
            onExternalPlaying = null
            server.load(entries, index)
            _current.value = null
            _external.value = ExternalMedia(entry.title, serverItemId = entry.itemId)
            _hasPrevious.value = server.hasPrevious
            _hasNext.value = server.hasNext
            pendingSeekMillis = if (restartFromBeginning) 0 else resumeFrom(entry.startMillis, entry.durationMillis)
            savedLocalPositionMillis = pendingSeekMillis
            streamCandidates = entry.candidates
            candidateIndex = 0
            streamUserAgent = null
            val active = player
            val keepMuted = active.isMuted()
            recoveryArmed = true
            subtitleMediaReloaded()
            active.setMedia(url = streamCandidates.first(), userAgent = null)
            if (keepMuted) active.setMuted(true)
            if (!playbackRequested) active.pause()
            positionJob = scope.launch {
                while (true) {
                    delay(SERVER_PROGRESS_INTERVAL_MILLIS)
                    reportServerProgress()
                }
            }
        }
    }

    /** Manual channel-only experiment. The connected car owns the compatibility video surface. */
    fun tryCompatibilityPlayback(): Boolean {
        if (_current.value == null || playJob?.isActive == true) return false
        val switched = activePlayer?.useCompatibilityEngine() == true
        // A manual choice is the user's: its failure is shown, not routed to backups.
        if (switched) autoCompatibilityCandidate = NO_AUTO_COMPATIBILITY
        return switched
    }

    fun useNativePlayback() { activePlayer?.useNativeEngine() }

    fun next() = step(+1)

    fun previous() = step(-1)

    fun togglePlayPause() {
        if (_state.value == PlaybackState.Playing) pause() else resume()
    }

    /** Moves to the state the user asked for, not a toggle: a tap while buffering (shown as playing) pauses. */
    fun setPlaying(playing: Boolean) {
        if (playing) resume() else pause()
    }

    fun pause() {
        stopLiveCaptions()
        playbackRequested = false
        activePlayer?.pause()
    }

    /**
     * AVPlayer reports EOF as Paused. Reopening or Play should restart an exhausted own video or
     * media-server item.
     */
    fun isLocalVideoFinished(): Boolean {
        val external = _external.value
        if (external?.localVideoId == null && external?.serverItemId == null) return false
        if (_state.value != PlaybackState.Paused && _state.value != PlaybackState.Ended) return false
        val active = activePlayer ?: return false
        val duration = active.durationMillis()?.takeIf { it > 0 } ?: return false
        return active.positionMillis() >= duration - 250
    }

    fun resume() {
        playbackRequested = true
        if (_state.value is PlaybackState.Error) retry() else {
            if (isLocalVideoFinished()) activePlayer?.seekTo(0)
            activePlayer?.play()
        }
    }

    fun retry() {
        stopLiveCaptions()
        playbackRequested = true
        val active = activePlayer ?: return
        val channel = _current.value
        if (channel != null) {
            playChannel(channel.id, queue, surface, keepSubtitles = true)
        } else {
            resetTracking()
            autoCompatibilityCandidate = NO_AUTO_COMPATIBILITY
            subtitleMediaReloaded()
            if (_external.value?.serverItemId != null && pendingSeekMillis == 0L) pendingSeekMillis = savedLocalPositionMillis
            active.retry()
        }
    }

    fun stop() {
        playbackRequested = false
        setSleepTimer(null)
        resetCandidates()
        recoveryArmed = false
        val leaving = localVideoProgress()
        positionJob?.cancel()
        positionJob = null
        if (leaving != null) scope.launch { localVideos?.savePosition(leaving.first, leaving.second) }
        server.leave(::serverPosition)
        playJob?.cancel()
        stateJob?.cancel()
        renderJob?.cancel()
        subtitleJob?.cancel()
        activePlayer?.let { leavingPlayer ->
            val barrier = CompletableDeferred<Unit>()
            stopBarrier = barrier
            leavingPlayer.releaseWhenStopped { barrier.complete(Unit) }
        }
        activePlayer = null
        resetSubtitles()
        _renderRevision.value++
        queue = emptyList()
        index = -1
        _current.value = null
        _external.value = null
        onExternalPlaying = null
        _hasPrevious.value = false
        _hasNext.value = false
        _state.value = PlaybackState.Idle
        _busy.value = false
    }

    /** A request that found nothing to play leaves the session idle when nothing else is loaded. */
    private fun settleIfNothingLoaded() {
        if (activePlayer == null && _current.value == null && _external.value == null) _busy.value = false
    }

    /**
     * The phone player screen went away. Playback keeps going (the mini player on the list screens
     * shows it and can stop it), whether or not a car is connected.
     */
    fun onPhonePlayerClosed() = Unit

    private fun step(delta: Int) {
        if (_external.value?.serverItemId != null) {
            if (server.entries.getOrNull(server.index + delta) != null) playServerItem(server.entries, server.index + delta, surface)
            return
        }
        val target = queue.getOrNull(index + delta) ?: return
        val targetIndex = index + delta
        resetSubtitles()
        resetCandidates()
        recoveryArmed = false
        playbackRequested = true
        _busy.value = true
        playJob?.cancel()
        playJob = scope.launch {
            stopBarrier?.await()
            val channel = repository.getChannel(target) ?: return@launch settleIfNothingLoaded()
            index = targetIndex
            start(channel)
        }
    }

    private suspend fun start(channel: Channel) {
        // Coming from a video: a reload may have finished for it while this request waited. Retry keeps the choice.
        if (_external.value != null) resetSubtitles()
        resetCandidates()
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
        streamCandidates = (listOf(channel.streamUrl) + backupStreams.get(channel.id)).distinct()
        candidateIndex = 0
        autoCompatibilityCandidate = NO_AUTO_COMPATIBILITY
        streamUserAgent = playlistUa ?: settingsUa
        recoveryArmed = true
        // Armed before setMedia: an error reported synchronously on load must wait for the lookup too.
        autoLookupPending = true
        val generation = candidateGeneration
        subtitleMediaReloaded()
        active.setMedia(url = streamCandidates.first(), userAgent = streamUserAgent)
        if (keepMuted) active.setMuted(true)
        if (!playbackRequested) active.pause()
        appendAutomaticCandidates(channel, generation)
    }

    /**
     * After the media is loaded (no added start latency): same-name channels of the playlist go after the
     * manual backups. Runs inside the play job, so a new play request or stop cancels it.
     */
    private suspend fun appendAutomaticCandidates(channel: Channel, generation: Int) {
        val automatic = try {
            val playlistChannels = repository.observeChannels(channel.playlistId).first()
            val unavailable = health?.observeUnavailableIds()?.first().orEmpty()
            autoBackupCandidates(channel, playlistChannels, unavailable, excludeUrls = streamCandidates.toSet())
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList() // the lookup is best effort: manual backups still apply
        }
        if (generation != candidateGeneration || _current.value?.id != channel.id || !recoveryArmed) return
        streamCandidates = streamCandidates + automatic
        autoLookupPending = false
        val held = heldError ?: return
        heldError = null
        val active = activePlayer ?: return
        if (playbackRequested && candidateIndex + 1 < streamCandidates.size) startNextCandidate(active)
        else show(held)
    }

    private fun resetCandidates() {
        streamCandidates = emptyList()
        candidateGeneration++
        autoLookupPending = false
        heldError = null
    }

    private fun startNextCandidate(active: StreamPlayer) {
        candidateIndex++
        _state.value = PlaybackState.Buffering
        val muted = active.isMuted()
        subtitleMediaReloaded()
        active.setMedia(streamCandidates[candidateIndex], streamUserAgent)
        if (muted) active.setMuted(true)
    }

    private fun onPlayerState(state: PlaybackState) {
        if (state != PlaybackState.Playing && liveCaptionState.value.active) stopLiveCaptions()
        if (state is PlaybackState.Error && recover(state)) return
        // The player moved on (paused, recovered, released) while an error waited for the lookup.
        heldError = null
        show(state)
    }

    private fun show(state: PlaybackState) {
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

    /**
     * Per explicit play/retry: the compatibility engine once per candidate, then the next candidate.
     * Keeps the channel, queue and metadata. False means the error is shown.
     */
    private fun recover(error: PlaybackState.Error): Boolean {
        val active = activePlayer ?: return false
        if (!playbackRequested || !recoveryArmed) return false
        val external = _external.value
        val media = when {
            external?.localVideoId != null -> RecoveryMedia.LocalVideo
            external?.serverItemId != null -> RecoveryMedia.ServerItem
            external != null -> RecoveryMedia.Cast
            _current.value != null -> RecoveryMedia.Channel
            else -> return false
        }
        val onCompatibility = active.usingCompatibilityEngine
        val input = RecoveryInput(
            kind = error.kind,
            onCompatibility = onCompatibility,
            compatibilityChosenAutomatically = onCompatibility && autoCompatibilityCandidate == candidateIndex,
            // While the phone shows the picture with a car connected, a switch would hand it to the car.
            compatibilityAvailable = active.compatibilityEngineAvailable && autoCompatibilityCandidate != candidateIndex &&
                !(_carConnected.value && watchOnPhone),
            media = media,
            candidateIndex = candidateIndex,
            candidateCount = if (media == RecoveryMedia.Channel || media == RecoveryMedia.ServerItem) streamCandidates.size else 1,
            // System PiP (also in the background) cannot follow the compatibility view, like AirPlay video.
            externalVideoRouteActive = active.externalVideoRouteActive || active.pictureInPictureActive,
        )
        var step = nextRecoveryStep(input)
        if (step == RecoveryStep.SwitchToCompatibility) {
            // Read before the switch: the leaving engine reports 0 while it stops.
            val position = active.positionMillis()
            if (active.useCompatibilityEngine()) {
                subtitleMediaReloaded()
                autoCompatibilityCandidate = candidateIndex
                // A failing engine may read 0: never resume before the last good spot.
                if ((media == RecoveryMedia.LocalVideo || media == RecoveryMedia.ServerItem) && pendingSeekMillis == 0L) {
                    pendingSeekMillis = maxOf(position, savedLocalPositionMillis)
                }
                _state.value = PlaybackState.Buffering
                analytics.track(
                    AnalyticsEvents.PLAYBACK_ENGINE_AUTO_SWITCHED,
                    surfaceParams() + (AnalyticsEvents.PARAM_ERROR to error.kind.name.lowercase()),
                )
                return true
            }
            step = nextRecoveryStep(input.copy(compatibilityAvailable = false))
        }
        if (step != RecoveryStep.NextCandidate) {
            // Out of candidates only because the same-name lookup has not finished: wait for it.
            val waitsForLookup = media == RecoveryMedia.Channel && autoLookupPending &&
                nextRecoveryStep(input.copy(compatibilityAvailable = false, candidateCount = candidateIndex + 2)) ==
                RecoveryStep.NextCandidate
            if (!waitsForLookup) return false
            heldError = error
            _state.value = PlaybackState.Buffering
            return true
        }
        // The transcode stream starts at 0: resume at the last good spot.
        if (media == RecoveryMedia.ServerItem && pendingSeekMillis == 0L) {
            pendingSeekMillis = maxOf(active.positionMillis(), savedLocalPositionMillis)
        }
        startNextCandidate(active)
        return true
    }

    private fun onExternalState(state: PlaybackState) {
        val external = _external.value
        if (external?.isBrowser == true) return // browser media never triggers receiver quota/cast analytics
        if (external?.localVideoId != null || external?.serverItemId != null) {
            var seekedTo: Long? = null
            if ((state is PlaybackState.Playing || state == PlaybackState.Ready) && pendingSeekMillis > 0) {
                seekedTo = pendingSeekMillis
                activePlayer?.seekTo(pendingSeekMillis)
                pendingSeekMillis = 0
            }
            if (external.serverItemId != null && pendingSeekMillis == 0L) {
                server.onState(state) { seekedTo ?: activePlayer?.positionMillis() ?: 0 }
            }
            return // own videos and server items are not casts: no quota, no cast analytics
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
        savedLocalPositionMillis = position
        localVideos?.savePosition(id, position)
    }

    /** Saves where the current video stopped before something else is loaded. */
    private suspend fun leaveLocalVideo() {
        positionJob?.cancel()
        positionJob = null
        saveLocalPosition()
        server.leave(::serverPosition)
        pendingSeekMillis = 0
        savedLocalPositionMillis = 0
    }

    /** The current server item's position; the last good spot while a resume seek is pending or after an error (a failing engine may read 0). */
    private fun serverPosition(): Long =
        if (pendingSeekMillis > 0 || _state.value is PlaybackState.Error) savedLocalPositionMillis
        else activePlayer?.positionMillis() ?: savedLocalPositionMillis

    private fun reportServerProgress() {
        val state = _state.value
        if (_external.value?.serverItemId == null || pendingSeekMillis > 0 || state is PlaybackState.Error || state == PlaybackState.Ended) return
        val position = activePlayer?.positionMillis() ?: return
        savedLocalPositionMillis = position
        server.tick(position, paused = _state.value == PlaybackState.Paused)
    }

    /**
     * Chooses a subtitle track: null is Off, [EXTERNAL_SUBTITLE_ID] the user's file, otherwise an embedded
     * track of [subtitleTracks]. Unknown ids are ignored. While the engine switches, the choice is applied
     * when the new engine reports its tracks.
     */
    fun selectSubtitle(id: String?) {
        stopLiveCaptions()
        val active = activePlayer ?: return
        subtitleIntent = when (id) {
            null -> SubtitleIntent.Off
            EXTERNAL_SUBTITLE_ID -> if (externalCues != null) SubtitleIntent.External else return
            else -> active.subtitleTracks.value.firstOrNull { it.id == id }
                ?.let { SubtitleIntent.Embedded(it.label, it.language) } ?: return
        }
        requestSubtitle(active, if (id == EXTERNAL_SUBTITLE_ID) null else id, force = true)
        publishSubtitles()
        updateCueTicker()
    }

    /** Re-reads the subtitle file of the loaded video after the user added or removed one. */
    fun reloadExternalSubtitles(videoId: String) {
        if (_external.value?.localVideoId != videoId) return
        val generation = subtitleGeneration
        scope.launch {
            val video = localVideos?.get(videoId)
            if (generation != subtitleGeneration || _external.value?.localVideoId != videoId) return@launch
            if (video?.subtitleFileName != null && loadExternalSubtitles(video.subtitleFileName)) return@launch
            if (generation != subtitleGeneration || _external.value?.localVideoId != videoId) return@launch
            externalCues = null
            if (subtitleIntent == SubtitleIntent.External) subtitleIntent = SubtitleIntent.Off
            syncSubtitles()
            updateCueTicker()
        }
    }

    /** Loads and selects the stored file; false (and nothing changed) when there is none or it has no cues. */
    private suspend fun loadExternalSubtitles(fileName: String?): Boolean {
        if (fileName == null) return false
        val generation = subtitleGeneration
        val cues = withContext(subtitleDispatcher) { localSubtitleText(fileName)?.let(::parseSubtitles) }
            ?.takeIf { it.size > 0 } ?: return false
        if (generation != subtitleGeneration) return false // newer media was requested while the file was read
        stopLiveCaptions()
        externalCues = cues
        subtitleIntent = SubtitleIntent.External
        syncSubtitles()
        cueJob?.cancel()
        cueJob = null
        updateCueTicker()
        return true
    }

    /** The cue ticker runs only while the external file is shown. */
    private fun updateCueTicker() {
        if (externalCues == null || subtitleIntent != SubtitleIntent.External) {
            cueJob?.cancel()
            cueJob = null
            updateCue()
            return
        }
        updateCue()
        if (cueJob?.isActive == true) return
        cueJob = scope.launch {
            while (true) {
                delay(CUE_INTERVAL_MILLIS)
                updateCue()
            }
        }
    }

    /** New media follows the engine default again. */
    private fun resetSubtitles() {
        stopLiveCaptions()
        subtitleGeneration++
        subtitleIntent = null
        externalCues = null
        cueJob?.cancel()
        cueJob = null
        lastSubtitleRequest = null
        subtitleRequestCount = 0
        _subtitleCue.value = null
        publishSubtitles()
    }

    /** A (re)loaded stream reports its own default, so the choice may be applied again. */
    private fun subtitleMediaReloaded() {
        stopLiveCaptions()
        lastSubtitleRequest = null
        subtitleRequestCount = 0
    }

    /** Asks the engine for [id] unless that request was already made [MAX_SAME_SUBTITLE_REQUESTS] times for the same track list. */
    private fun requestSubtitle(active: StreamPlayer, id: String?, force: Boolean = false) {
        val request = active.subtitleTracks.value to id
        if (force || request != lastSubtitleRequest) {
            lastSubtitleRequest = request
            subtitleRequestCount = 0
        }
        if (subtitleRequestCount >= MAX_SAME_SUBTITLE_REQUESTS) return
        subtitleRequestCount++
        active.selectSubtitle(id)
    }

    /** Makes the engine follow the intent, then republishes what it reports. */
    private fun syncSubtitles() {
        val active = activePlayer
        if (active != null) {
            reconcileSubtitle(subtitleIntent, active.subtitleTracks.value, active.selectedSubtitleId.value)
                ?.let { requestSubtitle(active, it.id) }
        }
        publishSubtitles()
    }

    private fun publishSubtitles() {
        val active = activePlayer
        val embedded = active?.subtitleTracks?.value.orEmpty()
        _subtitleTracks.value = if (externalCues != null) embedded + EXTERNAL_SUBTITLE_TRACK else embedded
        _selectedSubtitleId.value = when {
            active == null -> null
            subtitleIntent == SubtitleIntent.External -> EXTERNAL_SUBTITLE_ID
            else -> active.selectedSubtitleId.value
        }
    }

    private fun updateCue() {
        val cues = externalCues
        _subtitleCue.value = when {
            liveCaptionState.value.active -> liveCaptionState.value.text
            cues == null || subtitleIntent != SubtitleIntent.External -> null
            pendingSeekMillis > 0 -> null // before the resume seek the engine still reports the start
            else -> cues.textAt(activePlayer?.positionMillis() ?: 0)
        }
    }

    private fun resetTracking() {
        successTracked = false
        failureTracked = false
        watchedMarked = false
    }

    private fun surfaceParams() = mapOf(AnalyticsEvents.PARAM_SURFACE to surface.analyticsValue)

    private companion object {
        const val NO_AUTO_COMPATIBILITY = -1
        const val CUE_INTERVAL_MILLIS = 200L
        const val MAX_SAME_SUBTITLE_REQUESTS = 2
        val EXTERNAL_SUBTITLE_TRACK = SubtitleTrack(EXTERNAL_SUBTITLE_ID, "Subtitle file", null, isExternal = true)
    }
}
