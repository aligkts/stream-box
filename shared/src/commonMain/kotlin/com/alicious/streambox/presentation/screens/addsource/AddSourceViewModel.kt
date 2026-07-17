package com.alicious.streambox.presentation.screens.addsource

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.alicious.streambox.analytics.Analytics
import com.alicious.streambox.analytics.AnalyticsEvents
import com.alicious.streambox.domain.m3u.ImportM3uPlaylistUseCase
import com.alicious.streambox.domain.m3u.M3uImportError
import com.alicious.streambox.domain.m3u.M3uImportResult
import com.alicious.streambox.domain.repository.SettingsRepository
import com.alicious.streambox.domain.xtream.ImportXtreamPlaylistUseCase
import com.alicious.streambox.domain.xtream.XtreamImportError
import com.alicious.streambox.domain.xtream.XtreamImportResult
import com.alicious.streambox.util.UserFacingErrors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class AddSourceTab { M3U, XTREAM }

data class AddSourceUiState(
    val tab: AddSourceTab = AddSourceTab.M3U,
    val name: String = "",
    val m3uUrl: String = "",
    val userAgent: String = "",
    val xtreamServer: String = "",
    val xtreamUsername: String = "",
    val xtreamPassword: String = "",
    val passwordVisible: Boolean = false,
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val successPlaylistId: String? = null,
)

class AddSourceViewModel(
    private val importM3uPlaylist: ImportM3uPlaylistUseCase,
    private val importXtreamPlaylist: ImportXtreamPlaylistUseCase,
    private val settingsRepository: SettingsRepository,
    private val analytics: Analytics,
    initialTab: AddSourceTab = AddSourceTab.M3U,
) : ViewModel() {

    private val _state = MutableStateFlow(AddSourceUiState(tab = initialTab))
    val state: StateFlow<AddSourceUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val defaultUa = settingsRepository.getDefaultUserAgent()
            if (defaultUa.isNotBlank()) {
                _state.update { current ->
                    if (current.userAgent.isBlank()) {
                        current.copy(userAgent = defaultUa)
                    } else {
                        current
                    }
                }
            }
        }
    }

    fun onTabChange(tab: AddSourceTab) =
        _state.update { it.copy(tab = tab, errorMessage = null) }

    fun onNameChange(value: String) = _state.update { it.copy(name = value, errorMessage = null) }
    fun onM3uUrlChange(value: String) = _state.update { it.copy(m3uUrl = value, errorMessage = null) }
    fun onUserAgentChange(value: String) = _state.update { it.copy(userAgent = value, errorMessage = null) }
    fun onXtreamServerChange(value: String) = _state.update { it.copy(xtreamServer = value, errorMessage = null) }
    fun onXtreamUsernameChange(value: String) = _state.update { it.copy(xtreamUsername = value, errorMessage = null) }
    fun onXtreamPasswordChange(value: String) = _state.update { it.copy(xtreamPassword = value, errorMessage = null) }
    fun togglePasswordVisible() = _state.update { it.copy(passwordVisible = !it.passwordVisible) }

    fun consumeSuccess() = _state.update { it.copy(successPlaylistId = null) }

    fun import() {
        val current = _state.value
        if (current.isLoading) return
        val sourceType = current.tab.sourceTypeParam()
        analytics.track(
            AnalyticsEvents.PLAYLIST_ADD_STARTED,
            mapOf(AnalyticsEvents.PARAM_SOURCE_TYPE to sourceType),
        )
        viewModelScope.launch {
            _state.update { it.copy(isLoading = true, errorMessage = null) }
            when (current.tab) {
                AddSourceTab.M3U -> importM3u(current)
                AddSourceTab.XTREAM -> importXtream(current)
            }
        }
    }

    private suspend fun importM3u(current: AddSourceUiState) {
        when (
            val result = importM3uPlaylist(
                url = current.m3uUrl,
                name = current.name.ifBlank { null },
                userAgent = current.userAgent.ifBlank { null },
            )
        ) {
            is M3uImportResult.Success -> {
                analytics.track(
                    AnalyticsEvents.PLAYLIST_ADD_SUCCEEDED,
                    mapOf(AnalyticsEvents.PARAM_SOURCE_TYPE to "m3u"),
                )
                _state.update {
                    it.copy(isLoading = false, successPlaylistId = result.playlistId, errorMessage = null)
                }
            }
            is M3uImportResult.Failure -> {
                val message = result.error.toUserMessage()
                analytics.track(
                    AnalyticsEvents.PLAYLIST_ADD_FAILED,
                    mapOf(
                        AnalyticsEvents.PARAM_SOURCE_TYPE to "m3u",
                        AnalyticsEvents.PARAM_ERROR to result.error::class.simpleName.orEmpty(),
                    ),
                )
                _state.update { it.copy(isLoading = false, errorMessage = message) }
            }
        }
    }

    private suspend fun importXtream(current: AddSourceUiState) {
        when (
            val result = importXtreamPlaylist(
                serverUrl = current.xtreamServer,
                username = current.xtreamUsername,
                password = current.xtreamPassword,
                name = current.name.ifBlank { null },
            )
        ) {
            is XtreamImportResult.Success -> {
                analytics.track(
                    AnalyticsEvents.PLAYLIST_ADD_SUCCEEDED,
                    mapOf(AnalyticsEvents.PARAM_SOURCE_TYPE to "xtream"),
                )
                _state.update {
                    it.copy(isLoading = false, successPlaylistId = result.playlistId, errorMessage = null)
                }
            }
            is XtreamImportResult.Failure -> {
                val message = result.error.toUserMessage()
                analytics.track(
                    AnalyticsEvents.PLAYLIST_ADD_FAILED,
                    mapOf(
                        AnalyticsEvents.PARAM_SOURCE_TYPE to "xtream",
                        AnalyticsEvents.PARAM_ERROR to result.error::class.simpleName.orEmpty(),
                    ),
                )
                _state.update { it.copy(isLoading = false, errorMessage = message) }
            }
        }
    }
}

private fun AddSourceTab.sourceTypeParam(): String = when (this) {
    AddSourceTab.M3U -> "m3u"
    AddSourceTab.XTREAM -> "xtream"
}

private fun M3uImportError.toUserMessage(): String = when (this) {
    M3uImportError.InvalidUrl -> "Enter a valid http(s) M3U URL."
    M3uImportError.EmptyPlaylist -> "Playlist is empty or has no channels."
    is M3uImportError.HttpStatus -> UserFacingErrors.http(code)
    is M3uImportError.Network -> UserFacingErrors.network(message)
    is M3uImportError.Unexpected -> UserFacingErrors.unexpected(message)
}

private fun XtreamImportError.toUserMessage(): String = when (this) {
    XtreamImportError.InvalidInput -> "Enter server URL, username, and password."
    XtreamImportError.AuthFailed -> "XTREAM login failed. Check credentials."
    XtreamImportError.EmptyLiveList -> "No live channels found on this account."
    is XtreamImportError.HttpStatus -> UserFacingErrors.http(code)
    is XtreamImportError.Network -> UserFacingErrors.network(message)
    is XtreamImportError.Unexpected -> UserFacingErrors.unexpected(message)
}
