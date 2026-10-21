package com.alicious.streambox.presentation.screens.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.alicious.streambox.domain.playlist.ChannelHealthMonitor
import com.alicious.streambox.domain.playlist.RefreshAllPlaylistsUseCase
import com.alicious.streambox.domain.playlist.RefreshAllResult
import com.alicious.streambox.domain.repository.SettingsRepository
import com.alicious.streambox.platform.clearImageCache
import com.alicious.streambox.platform.platformAppVersion
import com.alicious.streambox.player.PipSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface SettingsStatus {
    data object UserAgentSaved : SettingsStatus
    data object UserAgentCleared : SettingsStatus
    data object CacheCleared : SettingsStatus
    data object RefreshError : SettingsStatus
    data object RefreshBusy : SettingsStatus
    data object RefreshEmpty : SettingsStatus
    data class RefreshOk(val count: Int) : SettingsStatus
    data class RefreshFailed(val playlistName: String) : SettingsStatus
}

data class SettingsUiState(
    val defaultUserAgent: String = "",
    val autoPip: Boolean = true,
    val refreshOnOpen: Boolean = false,
    val hideUnavailable: Boolean = true,
    val version: String = platformAppVersion(),
    val isRefreshing: Boolean = false,
    val isClearingCache: Boolean = false,
    val userAgentDialogVisible: Boolean = false,
    val userAgentDraft: String = "",
    val clearCacheConfirmVisible: Boolean = false,
    val status: SettingsStatus? = null,
)

class SettingsViewModel(
    private val settingsRepository: SettingsRepository,
    private val refreshAllPlaylists: RefreshAllPlaylistsUseCase,
    private val healthMonitor: ChannelHealthMonitor,
) : ViewModel() {

    private val busy = MutableStateFlow(BusyState())
    private val dialog = MutableStateFlow(DialogState())
    private var statusJob: Job? = null

    val ui: StateFlow<SettingsUiState> = combine(
        settingsRepository.observeDefaultUserAgent(),
        settingsRepository.observeAutoPip(),
        settingsRepository.observeHideUnavailable(),
        busy,
        dialog,
    ) { ua, autoPip, hideUnavailable, busyState, dialogState ->
        PipSession.autoEnabled = autoPip
        SettingsUiState(
            defaultUserAgent = ua,
            autoPip = autoPip,
            hideUnavailable = hideUnavailable,
            version = platformAppVersion(),
            isRefreshing = busyState.refreshing,
            isClearingCache = busyState.clearing,
            userAgentDialogVisible = dialogState.uaVisible,
            userAgentDraft = dialogState.uaDraft,
            clearCacheConfirmVisible = dialogState.clearConfirm,
            status = busyState.status,
        )
    }.combine(settingsRepository.observeRefreshOnOpen()) { state, enabled -> state.copy(refreshOnOpen = enabled) }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SettingsUiState(),
    )

    init {
        viewModelScope.launch {
            PipSession.autoEnabled = settingsRepository.getAutoPip()
        }
    }

    fun openUserAgentDialog() {
        dialog.update {
            it.copy(
                uaVisible = true,
                uaDraft = ui.value.defaultUserAgent,
            )
        }
    }

    fun dismissUserAgentDialog() {
        dialog.update { it.copy(uaVisible = false) }
    }

    fun onUserAgentDraftChange(value: String) {
        dialog.update { it.copy(uaDraft = value) }
    }

    fun saveUserAgent() {
        viewModelScope.launch {
            settingsRepository.setDefaultUserAgent(dialog.value.uaDraft)
            dialog.update { it.copy(uaVisible = false) }
            flashStatus(SettingsStatus.UserAgentSaved)
        }
    }

    fun clearUserAgent() {
        viewModelScope.launch {
            settingsRepository.setDefaultUserAgent("")
            dialog.update { it.copy(uaVisible = false, uaDraft = "") }
            flashStatus(SettingsStatus.UserAgentCleared)
        }
    }

    fun setRefreshOnOpen(enabled: Boolean) { viewModelScope.launch { settingsRepository.setRefreshOnOpen(enabled) } }

    fun setAutoPip(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setAutoPip(enabled)
            PipSession.autoEnabled = enabled
        }
    }

    fun setHideUnavailable(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setHideUnavailable(enabled)
            if (enabled) healthMonitor.requestCheck()
        }
    }

    fun refreshPlaylists() {
        if (busy.value.refreshing) return
        viewModelScope.launch {
            busy.update { it.copy(refreshing = true, status = null) }
            val status = try { when (val result = refreshAllPlaylists()) {
                RefreshAllResult.Busy -> SettingsStatus.RefreshBusy
                RefreshAllResult.Empty -> SettingsStatus.RefreshEmpty
                is RefreshAllResult.Success -> SettingsStatus.RefreshOk(result.updatedCount)
                is RefreshAllResult.PartialFailure ->
                    SettingsStatus.RefreshFailed(result.failedName)
            } } catch (e: CancellationException) { throw e }
            catch (_: Exception) { SettingsStatus.RefreshError }
            finally { busy.update { it.copy(refreshing = false) } }
            if (status != SettingsStatus.RefreshBusy) healthMonitor.requestCheck()
            flashStatus(status)
        }
    }

    fun openClearCacheConfirm() {
        dialog.update { it.copy(clearConfirm = true) }
    }

    fun dismissClearCacheConfirm() {
        dialog.update { it.copy(clearConfirm = false) }
    }

    fun clearCache() {
        if (busy.value.clearing) return
        viewModelScope.launch {
            dialog.update { it.copy(clearConfirm = false) }
            busy.update { it.copy(clearing = true, status = null) }
            runCatching { clearImageCache() }
            busy.update { it.copy(clearing = false) }
            flashStatus(SettingsStatus.CacheCleared)
        }
    }

    private fun flashStatus(status: SettingsStatus) {
        statusJob?.cancel()
        busy.update { it.copy(status = status) }
        statusJob = viewModelScope.launch {
            delay(2_500)
            busy.update { it.copy(status = null) }
        }
    }

    private data class BusyState(
        val refreshing: Boolean = false,
        val clearing: Boolean = false,
        val status: SettingsStatus? = null,
    )

    private data class DialogState(
        val uaVisible: Boolean = false,
        val uaDraft: String = "",
        val clearConfirm: Boolean = false,
    )
}
