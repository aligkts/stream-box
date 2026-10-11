package com.alicious.streambox.presentation.screens.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.alicious.streambox.domain.model.Channel
import com.alicious.streambox.domain.repository.PlaylistRepository
import com.alicious.streambox.domain.repository.SettingsRepository
import com.alicious.streambox.platform.setLandscapeLocked
import com.alicious.streambox.player.PlaybackSession
import com.alicious.streambox.player.PlaybackState
import com.alicious.streambox.player.PlaybackSurface
import com.alicious.streambox.player.PipSession
import com.alicious.streambox.player.StreamPlayer
import com.alicious.streambox.player.enterPictureInPicture
import com.alicious.streambox.player.isPictureInPictureSupported
import com.alicious.streambox.util.UserFacingErrors
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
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
) {
    val mode: PlayerMode get() = playerMode(carConnected, watchOnPhone)
}

class PlayerViewModel(
    initialChannelId: String,
    private val repository: PlaylistRepository,
    private val settingsRepository: SettingsRepository,
    private val session: PlaybackSession,
) : ViewModel() {

    val player: StreamPlayer get() = session.player

    val playbackState: StateFlow<PlaybackState> = session.state

    private val _ui = MutableStateFlow(
        PlayerUiState(
            pipSupported = isPictureInPictureSupported(),
            muted = session.player.isMuted(),
        ),
    )
    val ui: StateFlow<PlayerUiState> = _ui.asStateFlow()

    private var sleepJob: Job? = null
    private var statusJob: Job? = null

    init {
        PipSession.active = true
        viewModelScope.launch {
            PipSession.autoEnabled = settingsRepository.getAutoPip()
        }
        viewModelScope.launch {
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
            session.current.collect { channel ->
                _ui.update {
                    it.copy(
                        channel = channel ?: it.channel,
                        friendlyError = null,
                        pipSupported = isPictureInPictureSupported(),
                        controlsVisible = true,
                    )
                }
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
                PipSession.active = _ui.value.mode == PlayerMode.Local
            }
        }
        viewModelScope.launch {
            session.hasPrevious.collect { value -> _ui.update { it.copy(hasPrevious = value) } }
        }
        viewModelScope.launch {
            session.hasNext.collect { value -> _ui.update { it.copy(hasNext = value) } }
        }
        viewModelScope.launch {
            session.state.collect { state ->
                when (state) {
                    is PlaybackState.Playing, PlaybackState.Ready ->
                        _ui.update { it.copy(friendlyError = null) }
                    is PlaybackState.Error ->
                        _ui.update { it.copy(friendlyError = UserFacingErrors.playback(state.message)) }
                    else -> Unit
                }
            }
        }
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
        PipSession.active = _ui.value.mode == PlayerMode.Local
    }

    fun enterPip() {
        enterPictureInPicture()
    }

    fun openSleepMenu() {
        _ui.update { it.copy(sleepMenuVisible = true, controlsVisible = true) }
    }

    fun dismissSleepMenu() {
        _ui.update { it.copy(sleepMenuVisible = false) }
    }

    fun setSleepTimer(option: SleepTimerOption) {
        sleepJob?.cancel()
        _ui.update {
            it.copy(
                sleepTimer = option,
                sleepMenuVisible = false,
                sleepRemainingLabel = option.minutes?.let { m -> "${m}:00" },
            )
        }
        val minutes = option.minutes
        if (minutes == null) {
            flashStatus(PlayerStatus.SleepOff)
            return
        }
        flashStatus(PlayerStatus.SleepStarted(minutes))
        sleepJob = viewModelScope.launch {
            var remaining = minutes * 60
            while (remaining > 0) {
                val mins = remaining / 60
                val secs = remaining % 60
                _ui.update {
                    it.copy(sleepRemainingLabel = "$mins:${secs.toString().padStart(2, '0')}")
                }
                delay(1_000)
                remaining--
            }
            player.pause()
            _ui.update {
                it.copy(
                    sleepTimer = SleepTimerOption.Off,
                    sleepRemainingLabel = null,
                    controlsVisible = true,
                )
            }
            flashStatus(PlayerStatus.SleepEnded)
        }
    }

    fun retry() = session.retry()

    fun toggleControls() {
        if (_ui.value.mode == PlayerMode.Remote) return
        _ui.update { it.copy(controlsVisible = !it.controlsVisible) }
    }

    fun showControls() {
        _ui.update { it.copy(controlsVisible = true) }
    }

    fun hideControls() {
        if (_ui.value.sleepMenuVisible || _ui.value.mode == PlayerMode.Remote) return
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
        sleepJob?.cancel()
        statusJob?.cancel()
        PipSession.active = false
        if (_ui.value.landscapeLocked) {
            setLandscapeLocked(false)
        }
        session.onPhonePlayerClosed()
        super.onCleared()
    }
}
