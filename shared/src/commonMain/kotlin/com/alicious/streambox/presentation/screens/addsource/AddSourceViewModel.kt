package com.alicious.streambox.presentation.screens.addsource

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.alicious.streambox.analytics.Analytics
import com.alicious.streambox.analytics.AnalyticsEvents
import com.alicious.streambox.data.mediaserver.MediaServerError
import com.alicious.streambox.data.mediaserver.MediaServerUrls
import com.alicious.streambox.domain.playlist.copiedM3uUrl
import com.alicious.streambox.domain.m3u.ImportM3uPlaylistUseCase
import com.alicious.streambox.domain.m3u.M3uImportError
import com.alicious.streambox.domain.m3u.M3uImportResult
import com.alicious.streambox.domain.mediaserver.AddResult
import com.alicious.streambox.domain.mediaserver.MediaServerAccounts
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

enum class AddSourceTab { M3U, XTREAM, MEDIA_SERVER }

data class AddSourceUiState(
    val tab: AddSourceTab = AddSourceTab.M3U,
    val name: String = "",
    val m3uUrl: String = "",
    val userAgent: String = "",
    val xtreamServer: String = "",
    val xtreamUsername: String = "",
    val xtreamPassword: String = "",
    /** Media-server form. The password lives only here and is cleared after every attempt. */
    val mediaServerUrl: String = "",
    val mediaServerUsername: String = "",
    val mediaServerPassword: String = "",
    val mediaServerError: MediaServerError? = null,
    val passwordVisible: Boolean = false,
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val successPlaylistId: String? = null,
    /** Set when a media server was added; the screen opens it (not the channel list). */
    val mediaServerAddedId: String? = null,
) {
    val canSubmit: Boolean
        get() = when (tab) {
            AddSourceTab.M3U -> m3uUrl.isNotBlank()
            AddSourceTab.XTREAM ->
                xtreamServer.isNotBlank() && xtreamUsername.isNotBlank() && xtreamPassword.isNotBlank()
            AddSourceTab.MEDIA_SERVER ->
                mediaServerUrl.isNotBlank() && mediaServerUsername.isNotBlank() && mediaServerPassword.isNotEmpty()
        }

    /** The password would travel in clear: a typed `http://` address, or a bare host (which gets `http://`). */
    val showHttpWarning: Boolean
        get() = tab == AddSourceTab.MEDIA_SERVER &&
            MediaServerUrls.normalizeBaseUrl(mediaServerUrl)?.startsWith("http://") == true

    override fun toString(): String =
        "AddSourceUiState(tab=$tab, isLoading=$isLoading, mediaServerError=$mediaServerError)"
}

class AddSourceViewModel(
    private val importM3uPlaylist: ImportM3uPlaylistUseCase,
    private val importXtreamPlaylist: ImportXtreamPlaylistUseCase,
    private val settingsRepository: SettingsRepository,
    private val analytics: Analytics,
    private val mediaServerAccounts: MediaServerAccounts,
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

    /** Leaving or entering a tab drops a typed media-server password: it only lives for one attempt. */
    fun onTabChange(tab: AddSourceTab) =
        _state.update { it.copy(tab = tab, errorMessage = null, mediaServerError = null, mediaServerPassword = "") }

    /** Explicit gesture only: populate the form, never fetch or retain rejected clipboard contents. */
    fun onPasteM3u(text: String?) {
        if (_state.value.isLoading) return
        val url = copiedM3uUrl(text)
        _state.update { current ->
            if (url == null) current.copy(errorMessage = "Copy a single HTTP(S) M3U playlist link, then try Paste again.")
            else current.copy(tab = AddSourceTab.M3U, m3uUrl = url, mediaServerPassword = "", errorMessage = null, mediaServerError = null)
        }
    }

    fun onNameChange(value: String) = _state.update { it.copy(name = value, errorMessage = null) }
    fun onM3uUrlChange(value: String) = _state.update { it.copy(m3uUrl = value, errorMessage = null) }
    fun onUserAgentChange(value: String) = _state.update { it.copy(userAgent = value, errorMessage = null) }
    fun onXtreamServerChange(value: String) = _state.update { it.copy(xtreamServer = value, errorMessage = null) }
    fun onXtreamUsernameChange(value: String) = _state.update { it.copy(xtreamUsername = value, errorMessage = null) }
    fun onXtreamPasswordChange(value: String) = _state.update { it.copy(xtreamPassword = value, errorMessage = null) }
    fun onMediaServerUrlChange(value: String) =
        _state.update { it.copy(mediaServerUrl = value, mediaServerError = null) }
    fun onMediaServerUsernameChange(value: String) =
        _state.update { it.copy(mediaServerUsername = value, mediaServerError = null) }
    fun onMediaServerPasswordChange(value: String) =
        _state.update { it.copy(mediaServerPassword = value, mediaServerError = null) }
    fun togglePasswordVisible() = _state.update { it.copy(passwordVisible = !it.passwordVisible) }

    fun consumeSuccess() = _state.update { it.copy(successPlaylistId = null, mediaServerAddedId = null) }

    fun import() {
        val current = _state.value
        if (current.isLoading || !current.canSubmit) return
        val sourceType = current.tab.sourceTypeParam()
        analytics.track(
            AnalyticsEvents.PLAYLIST_ADD_STARTED,
            mapOf(AnalyticsEvents.PARAM_SOURCE_TYPE to sourceType),
        )
        viewModelScope.launch {
            _state.update { it.copy(isLoading = true, errorMessage = null, mediaServerError = null) }
            when (current.tab) {
                AddSourceTab.M3U -> importM3u(current)
                AddSourceTab.XTREAM -> importXtream(current)
                AddSourceTab.MEDIA_SERVER -> addMediaServer(current)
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

    /** Analytics carry only the source type: never the address, user, password or error detail. */
    private suspend fun addMediaServer(current: AddSourceUiState) {
        val result = try {
            mediaServerAccounts.add(
                url = current.mediaServerUrl,
                username = current.mediaServerUsername,
                password = current.mediaServerPassword,
            )
        } finally {
            _state.update { it.copy(mediaServerPassword = "") }
        }
        val params = mapOf(AnalyticsEvents.PARAM_SOURCE_TYPE to "media_server")
        when (result) {
            is AddResult.Added -> {
                analytics.track(AnalyticsEvents.PLAYLIST_ADD_SUCCEEDED, params)
                _state.update {
                    it.copy(isLoading = false, mediaServerAddedId = result.playlistId, mediaServerError = null)
                }
            }
            is AddResult.Failed -> {
                analytics.track(AnalyticsEvents.PLAYLIST_ADD_FAILED, params)
                _state.update { it.copy(isLoading = false, mediaServerError = result.error) }
            }
        }
    }
}

private fun AddSourceTab.sourceTypeParam(): String = when (this) {
    AddSourceTab.M3U -> "m3u"
    AddSourceTab.XTREAM -> "xtream"
    AddSourceTab.MEDIA_SERVER -> "media_server"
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
