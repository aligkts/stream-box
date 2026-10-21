package com.alicious.streambox.presentation.screens.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.alicious.streambox.domain.playlist.StartupPlaylistRefresh
import com.alicious.streambox.domain.mediaserver.MediaServerAccounts
import com.alicious.streambox.domain.model.Playlist
import com.alicious.streambox.domain.model.SourceType
import com.alicious.streambox.domain.repository.PlaylistRepository
import com.alicious.streambox.player.PlaybackSession
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class HomeViewModel(
    private val repository: PlaylistRepository,
    private val mediaServerAccounts: MediaServerAccounts,
    private val session: PlaybackSession,
    private val startupRefresh: StartupPlaylistRefresh,
) : ViewModel() {
    val playlists: StateFlow<List<Playlist>> = repository
        .observePlaylists()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList(),
        )

    val startupRefreshState = startupRefresh.state
    fun dismissStartupRefresh() = startupRefresh.dismiss()

    private val _pendingDelete = MutableStateFlow<Playlist?>(null)
    val pendingDelete: StateFlow<Playlist?> = _pendingDelete.asStateFlow()

    fun requestDelete(playlist: Playlist) {
        _pendingDelete.value = playlist
    }

    fun cancelDelete() {
        _pendingDelete.value = null
    }

    fun confirmDelete() {
        // Taken and cleared at once, so a second tap cannot start a second removal.
        val playlist = _pendingDelete.value ?: return
        _pendingDelete.value = null
        val hasServerItems = playlist.sourceType == SourceType.MEDIA_SERVER || playlist.sourceType == SourceType.XTREAM
        if (hasServerItems && session.currentServerPlaylistId == playlist.id) {
            // Its item stops (and reports where) while the token or account still works, instead of a dead session.
            session.stop()
        }
        viewModelScope.launch {
            // A media server is logged out first and its token deleted before the row.
            if (playlist.sourceType == SourceType.MEDIA_SERVER) {
                mediaServerAccounts.remove(playlist.id)
            } else {
                repository.deletePlaylist(playlist.id)
            }
        }
    }
}
