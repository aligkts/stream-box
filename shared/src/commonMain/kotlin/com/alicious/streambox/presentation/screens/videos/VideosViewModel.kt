package com.alicious.streambox.presentation.screens.videos

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.alicious.streambox.domain.model.LocalVideo
import com.alicious.streambox.domain.repository.LocalVideoRepository
import com.alicious.streambox.platform.ImportStatus
import com.alicious.streambox.platform.LocalVideoFiles
import com.alicious.streambox.platform.LocalVideoImport
import com.alicious.streambox.player.PlaybackSession
import com.alicious.streambox.player.PlaybackSurface
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class VideosUiState(
    val videos: List<LocalVideo> = emptyList(),
    val carConnected: Boolean = false,
    val importStatus: ImportStatus = ImportStatus.IDLE,
    val playingId: String? = null,
)

/** The user's own videos, shared between phone and car playback. */
class VideosViewModel(
    private val repository: LocalVideoRepository,
    private val session: PlaybackSession,
    private val deleteFile: (String) -> Unit = LocalVideoFiles::delete,
) : ViewModel() {

    val state: StateFlow<VideosUiState> = combine(
        repository.observeAll(),
        session.carConnectedState,
        LocalVideoImport.status,
        session.external,
    ) { videos, car, importing, external ->
        VideosUiState(videos, car, importing, external?.localVideoId)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), VideosUiState())

    fun pickFromFiles() {
        LocalVideoImport.pickFromFiles?.invoke()
    }

    fun pickFromPhotos() {
        LocalVideoImport.pickFromPhotos?.invoke()
    }

    fun play(video: LocalVideo) {
        if (session.external.value?.localVideoId == video.id && session.state.value !is com.alicious.streambox.player.PlaybackState.Error && !session.isLocalVideoFinished()) return
        session.playLocalVideo(video.id, PlaybackSurface.PHONE)
    }

    fun delete(video: LocalVideo) {
        if (session.external.value?.localVideoId == video.id) session.stop()
        viewModelScope.launch {
            // The list snapshot may predate a subtitle the player attached since, so read the row again.
            val current = repository.get(video.id) ?: video
            repository.delete(video.id)
            deleteFile(current.fileName)
            (current.subtitleFileName ?: video.subtitleFileName)?.let(deleteFile)
        }
    }
}
