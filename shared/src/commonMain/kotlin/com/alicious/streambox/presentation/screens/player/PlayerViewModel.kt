package com.alicious.streambox.presentation.screens.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.alicious.streambox.analytics.Analytics
import com.alicious.streambox.analytics.AnalyticsEvents
import com.alicious.streambox.domain.model.Channel
import com.alicious.streambox.domain.repository.PlaylistRepository
import com.alicious.streambox.domain.repository.SettingsRepository
import com.alicious.streambox.platform.setLandscapeLocked
import com.alicious.streambox.player.PlaybackState
import com.alicious.streambox.player.PipSession
import com.alicious.streambox.player.StreamPlayer
import com.alicious.streambox.player.StreamPlayerFactory
import com.alicious.streambox.player.enterPictureInPicture
import com.alicious.streambox.player.isPictureInPictureSupported
import com.alicious.streambox.util.UserFacingErrors
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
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
)

class PlayerViewModel(
    initialChannelId: String,
    private val repository: PlaylistRepository,
    private val settingsRepository: SettingsRepository,
    playerFactory: StreamPlayerFactory,
    private val analytics: Analytics,
) : ViewModel() {

    val player: StreamPlayer = playerFactory.create()

    val playbackState: StateFlow<PlaybackState> = player.state

    private val _ui = MutableStateFlow(
        PlayerUiState(pipSupported = isPictureInPictureSupported()),
    )
    val ui: StateFlow<PlayerUiState> = _ui.asStateFlow()

    private var playlistChannels: List<Channel> = emptyList()
    private var currentIndex: Int = -1
    private var playSucceededTracked = false
    private var playFailedTracked = false
    private var sleepJob: Job? = null
    private var statusJob: Job? = null

    init {
        PipSession.active = true
        viewModelScope.launch {
            PipSession.autoEnabled = settingsRepository.getAutoPip()
        }
        viewModelScope.launch {
            val channel = repository.getChannel(initialChannelId) ?: return@launch
            playlistChannels = repository.observeChannels(
                playlistId = channel.playlistId,
                categoryId = null,
                query = null,
            ).first()
            val index = playlistChannels.indexOfFirst { it.id == channel.id }
            if (index < 0) {
                playlistChannels = listOf(channel)
                playChannelAt(0)
            } else {
                playChannelAt(index)
            }
        }
        viewModelScope.launch {
            player.state
                .map { it to UserFacingErrors.playback((it as? PlaybackState.Error)?.message) }
                .distinctUntilChanged()
                .collect { (state, friendly) ->
                    when (state) {
                        is PlaybackState.Playing, PlaybackState.Ready -> {
                            _ui.update { it.copy(friendlyError = null) }
                            if (!playSucceededTracked) {
                                playSucceededTracked = true
                                analytics.track(AnalyticsEvents.CHANNEL_PLAY_SUCCEEDED)
                            }
                        }
                        is PlaybackState.Error -> {
                            _ui.update { it.copy(friendlyError = friendly) }
                            if (!playFailedTracked) {
                                playFailedTracked = true
                                analytics.track(
                                    AnalyticsEvents.CHANNEL_PLAY_FAILED,
                                    mapOf(AnalyticsEvents.PARAM_ERROR to "playback"),
                                )
                            }
                        }
                        else -> Unit
                    }
                }
        }
    }

    fun playPrevious() {
        if (currentIndex <= 0) return
        playChannelAt(currentIndex - 1)
    }

    fun playNext() {
        if (currentIndex < 0 || currentIndex >= playlistChannels.lastIndex) return
        playChannelAt(currentIndex + 1)
    }

    private fun playChannelAt(index: Int) {
        val channel = playlistChannels.getOrNull(index) ?: return
        currentIndex = index
        playSucceededTracked = false
        playFailedTracked = false
        _ui.update {
            it.copy(
                channel = channel,
                hasPrevious = index > 0,
                hasNext = index < playlistChannels.lastIndex,
                friendlyError = null,
                pipSupported = isPictureInPictureSupported(),
                controlsVisible = true,
            )
        }
        viewModelScope.launch {
            analytics.track(AnalyticsEvents.CHANNEL_PLAY_STARTED)
            val playlist = repository.getPlaylist(channel.playlistId)
            val keepMuted = player.isMuted()
            val playlistUa = playlist?.userAgent?.trim()?.takeIf { it.isNotEmpty() }
            val settingsUa = settingsRepository.getDefaultUserAgent().trim().takeIf { it.isNotEmpty() }
            player.setMedia(
                url = channel.streamUrl,
                userAgent = playlistUa ?: settingsUa,
            )
            if (keepMuted) player.setMuted(true)
        }
    }

    fun togglePlayPause() = player.togglePlayPause()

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

    fun retry() {
        playFailedTracked = false
        playSucceededTracked = false
        analytics.track(AnalyticsEvents.CHANNEL_PLAY_STARTED)
        player.retry()
    }

    fun toggleControls() {
        _ui.update { it.copy(controlsVisible = !it.controlsVisible) }
    }

    fun showControls() {
        _ui.update { it.copy(controlsVisible = true) }
    }

    fun hideControls() {
        if (_ui.value.sleepMenuVisible) return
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
        player.release()
        super.onCleared()
    }
}
