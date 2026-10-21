package com.alicious.streambox.presentation.screens.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.alicious.streambox.domain.model.Channel
import com.alicious.streambox.domain.repository.LocalVideoRepository
import com.alicious.streambox.domain.repository.PlaylistRepository
import com.alicious.streambox.domain.repository.SettingsRepository
import com.alicious.streambox.platform.LocalSubtitleAttacher
import com.alicious.streambox.platform.LocalSubtitleImport
import com.alicious.streambox.platform.LocalVideoFiles
import com.alicious.streambox.platform.SubtitleImportResult
import com.alicious.streambox.platform.setLandscapeLocked
import com.alicious.streambox.player.BackupStreams
import com.alicious.streambox.player.PlaybackSession
import com.alicious.streambox.player.PlaybackState
import com.alicious.streambox.player.PlaybackSurface
import com.alicious.streambox.player.PipSession
import com.alicious.streambox.player.StreamPlayer
import com.alicious.streambox.player.LiveCaptionPlatform
import com.alicious.streambox.player.LiveCaptionState
import com.alicious.streambox.player.SubtitleTrack
import com.alicious.streambox.player.enterPictureInPicture
import com.alicious.streambox.player.isPictureInPictureSupported
import com.alicious.streambox.util.UserFacingErrors
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class SleepTimerOption(val minutes: Int?) {
    Off(null),
    Min15(15),
    Min30(30),
    Min45(45),
    Min60(60),
}

sealed interface PlayerStatus {
    data object LandscapeLocked : PlayerStatus
    data object RotationUnlocked : PlayerStatus
    data object SleepOff : PlayerStatus
    data class SleepStarted(val minutes: Int) : PlayerStatus
    data object SleepEnded : PlayerStatus
    data object BackupsSaved : PlayerStatus
    data object SubtitlesAdded : PlayerStatus
    data class SubtitlesFailed(val result: SubtitleImportResult) : PlayerStatus
}

/** Which parts of the player chrome are on screen. */
data class PlayerChrome(
    val topBar: Boolean,
    val transport: Boolean,
)

/**
 * The top bar (back button) must stay reachable when playback fails; otherwise there is
 * no way out of the player on iOS. Transport controls are meaningless in the error state.
 */
fun playerChrome(
    controlsVisible: Boolean,
    playback: PlaybackState,
    mode: PlayerMode = PlayerMode.Local,
): PlayerChrome {
    val failed = playback is PlaybackState.Error
    // A remote has no picture to get out of the way of, so its controls never hide.
    val visible = controlsVisible || mode == PlayerMode.Remote
    return PlayerChrome(
        topBar = visible || failed,
        transport = visible && !failed,
    )
}

/** How the phone's player screen behaves. */
enum class PlayerMode {
    /** The phone shows the video. */
    Local,

    /** A car is showing the playback; the phone is a remote for it. */
    Remote,
}

fun playerMode(carConnected: Boolean, watchOnPhone: Boolean): PlayerMode =
    if (carConnected && !watchOnPhone) PlayerMode.Remote else PlayerMode.Local

data class PlayerUiState(
    val channel: Channel? = null,
    val localVideoId: String? = null,
    val localVideoTitle: String? = null,
    /** A media-server item: seekable like an own video, but it has no subtitle file to add. */
    val serverItemId: String? = null,
    val positionMillis: Long = 0,
    val durationMillis: Long? = null,
    val controlsVisible: Boolean = true,
    val friendlyError: String? = null,
    val muted: Boolean = false,
    val pipSupported: Boolean = false,
    val hasPrevious: Boolean = false,
    val hasNext: Boolean = false,
    val landscapeLocked: Boolean = false,
    val sleepTimer: SleepTimerOption = SleepTimerOption.Off,
    val sleepRemainingLabel: String? = null,
    val sleepMenuVisible: Boolean = false,
    val status: PlayerStatus? = null,
    val carConnected: Boolean = false,
    val watchOnPhone: Boolean = false,
    val carMode: Boolean = false,
    val compatibilityAvailable: Boolean = false,
    val usingCompatibility: Boolean = false,
    val airPlayVisible: Boolean = true,
    val compatibilityNotice: String? = null,
    val backupEditorChannelId: String? = null,
    val backupText: String = "",
    val backupError: String? = null,
    val backupSaving: Boolean = false,
    val subtitleTracks: List<SubtitleTrack> = emptyList(),
    /** Null is Off. */
    val selectedSubtitleId: String? = null,
    /** Current line of the user's subtitle file; null while none shows. */
    val subtitleCue: String? = null,
    val subtitleMenuVisible: Boolean = false,
    val liveCaptionState: LiveCaptionState = LiveCaptionState(),
    val canStartLiveCaptions: Boolean = false,
    /** A local video, and the platform has a file picker. */
    val canAddSubtitles: Boolean = false,
    val hasSubtitleFile: Boolean = false,
) {
    val title: String get() = channel?.name ?: localVideoTitle.orEmpty()
    /** An own video or a media-server item with a known duration. */
    val seekable: Boolean get() = (localVideoId != null || serverItemId != null) && durationMillis != null
    val mode: PlayerMode get() = playerMode(carConnected, watchOnPhone && !usingCompatibility)
}

class PlayerViewModel(
    initialChannelId: String,
    private val repository: PlaylistRepository,
    private val settingsRepository: SettingsRepository,
    private val session: PlaybackSession,
    private val initialLocalVideoId: String? = null,
    private val localVideos: LocalVideoRepository? = null,
    /** Opened for what is already playing (e.g. from the Library screen): adopt the session, start nothing. */
    private val resumeSession: Boolean = false,
    deleteSubtitleFile: (String) -> Unit = LocalVideoFiles::delete,
    ioDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {

    private val subtitleAttacher = localVideos?.let { LocalSubtitleAttacher(it, delete = deleteSubtitleFile, ioDispatcher = ioDispatcher) }

    val player: StreamPlayer get() = session.player

    val playbackState: StateFlow<PlaybackState> = session.state

    private val _ui = MutableStateFlow(
        PlayerUiState(
            watchOnPhone = resumeSession && session.watchOnPhone,
            pipSupported = isPictureInPictureSupported(),
            muted = session.activePlayerOrNull?.isMuted() ?: false,
            compatibilityAvailable = session.compatibilityEngineAvailable,
            usingCompatibility = session.usingCompatibilityEngine,
        ),
    )
    val ui: StateFlow<PlayerUiState> = _ui.asStateFlow()

    private var statusJob: Job? = null

    init {
        viewModelScope.launch {
            session.external.collectLatest { media ->
                if (media?.localVideoId != null || media?.serverItemId != null) {
                    while (true) {
                        syncProgress()
                        delay(500)
                    }
                }
            }
        }
        viewModelScope.launch {
            session.sleepTimer.collect { timer ->
                _ui.update { it.copy(
                    sleepTimer = SleepTimerOption.entries.firstOrNull { option -> option.minutes == timer.minutes } ?: SleepTimerOption.Off,
                    sleepRemainingLabel = if (timer.minutes == null) null else
                        "${timer.remainingSeconds / 60}:${(timer.remainingSeconds % 60).toString().padStart(2, '0')}",
                ) }
            }
        }
        PipSession.active = true
        viewModelScope.launch {
            PipSession.autoEnabled = settingsRepository.getAutoPip()
        }
        viewModelScope.launch {
            if (resumeSession) return@launch
            if (initialLocalVideoId != null) {
                if (session.external.value?.localVideoId != initialLocalVideoId || session.state.value is PlaybackState.Error || session.isLocalVideoFinished()) {
                    session.playLocalVideo(initialLocalVideoId, PlaybackSurface.PHONE)
                }
                return@launch
            }
            val channel = repository.getChannel(initialChannelId) ?: return@launch
            // Already playing here (e.g. started from the car): adopt it instead of restarting.
            if (session.current.value?.id == channel.id) return@launch
            val queue = repository.observeChannels(
                playlistId = channel.playlistId,
                categoryId = null,
                query = null,
            ).first().map { it.id }
            session.play(channel.id, queue, PlaybackSurface.PHONE)
        }
        viewModelScope.launch {
            combine(session.current, session.external) { channel, external -> channel to external }.collect { (channel, external) ->
                _ui.update {
                    it.copy(
                        channel = channel,
                        localVideoId = external?.localVideoId,
                        localVideoTitle = external?.title,
                        serverItemId = external?.serverItemId,
                        canAddSubtitles = canAddSubtitles(external?.localVideoId),
                        positionMillis = 0,
                        durationMillis = null,
                        backupEditorChannelId = null,
                        backupError = null,
                        friendlyError = null,
                        controlsVisible = true,
                    )
                }
                syncEngineUi()
            }
        }
        viewModelScope.launch {
            session.carConnectedState.collect { connected ->
                _ui.update {
                    it.copy(
                        carConnected = connected,
                        // The choice to watch on the phone only lasts for one car connection.
                        watchOnPhone = it.watchOnPhone && connected,
                        controlsVisible = true,
                    )
                }
                syncEngineUi()
            }
        }
        viewModelScope.launch {
            combine(session.subtitleTracks, session.selectedSubtitleId, session.subtitleCue) { tracks, selected, cue ->
                Triple(tracks, selected, cue)
            }.collect { (tracks, selected, cue) ->
                _ui.update { it.copy(
                    subtitleTracks = tracks,
                    selectedSubtitleId = selected,
                    subtitleCue = cue,
                    hasSubtitleFile = tracks.any { track -> track.isExternal },
                ) }
            }
        }
        viewModelScope.launch {
            session.liveCaptionState.collect { state ->
                _ui.update { it.copy(liveCaptionState = state, canStartLiveCaptions = session.canStartLiveCaptions) }
            }
        }
        viewModelScope.launch {
            LocalSubtitleImport.outcomes.collect { outcome ->
                // Only the video on screen; a pick for another video (e.g. after Next) is stale.
                if (outcome.videoId != session.external.value?.localVideoId) return@collect
                if (outcome.result == SubtitleImportResult.ADDED) {
                    session.reloadExternalSubtitles(outcome.videoId)
                    flashStatus(PlayerStatus.SubtitlesAdded)
                } else {
                    flashStatus(PlayerStatus.SubtitlesFailed(outcome.result))
                }
            }
        }
        viewModelScope.launch {
            session.hasPrevious.collect { value -> _ui.update { it.copy(hasPrevious = value) } }
        }
        viewModelScope.launch {
            session.hasNext.collect { value -> _ui.update { it.copy(hasNext = value) } }
        }
        viewModelScope.launch {
            session.renderRevision.collect { syncEngineUi() }
        }
        viewModelScope.launch {
            session.state.collect { state ->
                syncEngineUi()
                when (state) {
                    is PlaybackState.Playing, PlaybackState.Ready ->
                        _ui.update { it.copy(friendlyError = null) }
                    is PlaybackState.Error ->
                        _ui.update { it.copy(friendlyError = if (session.external.value?.localVideoId != null) {
                            if (state.message == "Video unavailable. Import it again from Files or Photos.") state.message
                            else "Could not play this video. Retry or import it again from Files or Photos."
                        } else UserFacingErrors.playback(state.message)) }
                    else -> Unit
                }
            }
        }
    }

    private fun syncProgress() {
        val external = session.external.value
        if ((external?.localVideoId == null && external?.serverItemId == null) || session.state.value == PlaybackState.Idle || session.state.value is PlaybackState.Error) return
        val duration = player.durationMillis()?.takeIf { it > 0 }
        _ui.update { it.copy(positionMillis = player.positionMillis().coerceAtLeast(0), durationMillis = duration) }
    }

    fun seekTo(millis: Long) {
        val duration = _ui.value.durationMillis ?: return
        if ((_ui.value.localVideoId == null && _ui.value.serverItemId == null) || session.state.value is PlaybackState.Error) return
        session.seekWithCaptionsReset(millis.coerceIn(0, duration))
        syncProgress()
        showControls()
    }

    private fun syncEngineUi() {
        _ui.update { it.copy(canStartLiveCaptions = session.canStartLiveCaptions) }
        val compatible = session.usingCompatibilityEngine
        _ui.update {
            val next = it.copy(
                compatibilityAvailable = session.current.value != null && session.compatibilityEngineAvailable,
                usingCompatibility = compatible,
            )
            val chrome = engineChrome(compatible, isPictureInPictureSupported(), next.mode == PlayerMode.Remote)
            next.copy(pipSupported = chrome.showPip, airPlayVisible = chrome.showAirPlay, compatibilityNotice = chrome.notice)
        }
        PipSession.active = !compatible && !_ui.value.carMode && _ui.value.mode == PlayerMode.Local
    }

    fun toggleCompatibilityEngine() {
        if (session.current.value == null) return
        if (_ui.value.usingCompatibility) session.useNativePlayback() else session.tryCompatibilityPlayback()
        syncEngineUi()
        showControls()
    }

    fun playPrevious() = session.previous()

    fun playNext() = session.next()

    fun togglePlayPause() = session.togglePlayPause()

    fun toggleMute() {
        val next = !player.isMuted()
        player.setMuted(next)
        _ui.update { it.copy(muted = next) }
        showControls()
    }

    fun toggleLandscapeLock() {
        val next = !_ui.value.landscapeLocked
        setLandscapeLocked(next)
        _ui.update { it.copy(landscapeLocked = next) }
        showControls()
        flashStatus(if (next) PlayerStatus.LandscapeLocked else PlayerStatus.RotationUnlocked)
    }

    /** With a car connected, switches between the remote and watching on the phone. */
    fun setWatchOnPhone(value: Boolean) {
        _ui.update { it.copy(watchOnPhone = value && it.carConnected, controlsVisible = true) }
        session.watchOnPhone = _ui.value.watchOnPhone
        syncEngineUi()
    }

    fun setCarMode(enabled: Boolean) {
        _ui.update { it.copy(carMode = enabled, controlsVisible = true) }
        PipSession.active = !_ui.value.usingCompatibility && !enabled && _ui.value.mode == PlayerMode.Local
    }

    fun openBackups() {
        val channelId = session.current.value?.id ?: return
        viewModelScope.launch {
            val text = BackupStreams(settingsRepository).get(channelId).joinToString("\n")
            if (session.current.value?.id == channelId) {
                _ui.update { it.copy(backupEditorChannelId = channelId, backupText = text, backupError = null, controlsVisible = true) }
            }
        }
    }

    fun editBackups(text: String) { _ui.update { it.copy(backupText = text, backupError = null) } }
    fun dismissBackups() { if (!_ui.value.backupSaving) _ui.update { it.copy(backupEditorChannelId = null) } }

    fun saveBackups() {
        val editing = _ui.value
        val channelId = editing.backupEditorChannelId ?: return
        if (editing.backupSaving) return
        _ui.update { it.copy(backupSaving = true) }
        viewModelScope.launch {
            try {
                val saved = BackupStreams(settingsRepository).save(channelId, editing.backupText)
                if (_ui.value.backupEditorChannelId == channelId) {
                    _ui.update { it.copy(
                        backupEditorChannelId = if (saved) null else channelId,
                        backupError = if (saved) null else "Enter up to 5 valid HTTP or HTTPS URLs, one per line.",
                    ) }
                    if (saved) flashStatus(PlayerStatus.BackupsSaved)
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _ui.update { it.copy(backupError = "Could not save backup URLs. Please try again.") }
            } finally {
                _ui.update { it.copy(backupSaving = false) }
            }
        }
    }

    fun stop() = session.stop()

    fun enterPip() {
        enterPictureInPicture()
    }

    fun openSleepMenu() {
        _ui.update { it.copy(sleepMenuVisible = true, controlsVisible = true) }
    }

    fun dismissSleepMenu() {
        _ui.update { it.copy(sleepMenuVisible = false) }
    }

    private fun canAddSubtitles(localVideoId: String?): Boolean =
        localVideoId != null && subtitleAttacher != null && LocalSubtitleImport.pick != null

    fun startLiveCaptions(locale: String) { session.startLiveCaptions(locale) }
    fun stopLiveCaptions() { session.stopLiveCaptions() }

    fun openSubtitleMenu() {
        syncEngineUi()
        val localVideoId = session.external.value?.localVideoId
        _ui.update { it.copy(subtitleMenuVisible = true, controlsVisible = true, canAddSubtitles = canAddSubtitles(localVideoId)) }
    }

    fun dismissSubtitleMenu() {
        _ui.update { it.copy(subtitleMenuVisible = false) }
    }

    /** Null turns subtitles off. In Remote mode this changes what the car shows. */
    fun selectSubtitle(id: String?) {
        session.selectSubtitle(id)
        _ui.update { it.copy(subtitleMenuVisible = false) }
        showControls()
    }

    /** Opens the system file picker; the result comes back through [LocalSubtitleImport.outcomes]. */
    fun addSubtitleFile() {
        val id = session.external.value?.localVideoId ?: return
        _ui.update { it.copy(subtitleMenuVisible = false) }
        LocalSubtitleImport.pick?.invoke(id)
    }

    fun removeSubtitleFile() {
        val id = session.external.value?.localVideoId ?: return
        val attacher = subtitleAttacher ?: return
        _ui.update { it.copy(subtitleMenuVisible = false) }
        viewModelScope.launch {
            try {
                attacher.remove(id)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // The row keeps its file name; reloading below shows what is really stored.
            }
            session.reloadExternalSubtitles(id)
        }
    }

    fun setSleepTimer(option: SleepTimerOption) {
        session.setSleepTimer(option.minutes)
        _ui.update { it.copy(sleepMenuVisible = false) }
        flashStatus(option.minutes?.let { PlayerStatus.SleepStarted(it) } ?: PlayerStatus.SleepOff)
    }

    fun retry() {
        val id = session.external.value?.localVideoId
        if (id != null) session.playLocalVideo(id, PlaybackSurface.PHONE) else session.retry()
    }

    fun toggleControls() {
        if (_ui.value.mode == PlayerMode.Remote || _ui.value.carMode) return
        _ui.update { it.copy(controlsVisible = !it.controlsVisible) }
    }

    fun showControls() {
        _ui.update { it.copy(controlsVisible = true) }
    }

    fun hideControls() {
        if (_ui.value.sleepMenuVisible || _ui.value.subtitleMenuVisible || _ui.value.backupEditorChannelId != null || _ui.value.carMode || _ui.value.mode == PlayerMode.Remote) return
        _ui.update { it.copy(controlsVisible = false) }
    }

    private fun flashStatus(status: PlayerStatus) {
        statusJob?.cancel()
        _ui.update { it.copy(status = status) }
        statusJob = viewModelScope.launch {
            delay(2_200)
            _ui.update { it.copy(status = null) }
        }
    }

    override fun onCleared() {
        statusJob?.cancel()
        PipSession.active = false
        // The phone no longer shows the picture.
        if (_ui.value.watchOnPhone) session.watchOnPhone = false
        if (_ui.value.landscapeLocked) {
            setLandscapeLocked(false)
        }
        session.onPhonePlayerClosed()
        super.onCleared()
    }
}
