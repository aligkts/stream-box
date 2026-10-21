package com.alicious.streambox.presentation.components

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.alicious.streambox.domain.model.Channel
import com.alicious.streambox.player.ExternalMedia
import com.alicious.streambox.player.PlaybackSession
import com.alicious.streambox.player.PlaybackState
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

data class NowPlayingBarState(
    val visible: Boolean = false,
    /** Null for a cast from another app, which has no player screen to open. */
    val channelId: String? = null,
    val localVideoId: String? = null,
    /** A media-server item; it reopens the player on the running session. */
    val serverItemId: String? = null,
    val isBrowser: Boolean = false,
    val title: String? = null,
    val logoUrl: String? = null,
    val playing: Boolean = false,
    val onCar: Boolean = false,
    val hasNext: Boolean = false,
) {
    val canOpenPlayer: Boolean get() = channelId != null || localVideoId != null || serverItemId != null || isBrowser
}

internal fun nowPlayingBar(
    channel: Channel?,
    external: ExternalMedia?,
    state: PlaybackState,
    onCar: Boolean,
    hasNext: Boolean,
): NowPlayingBarState {
    if (state == PlaybackState.Idle || (channel == null && external == null)) return NowPlayingBarState()
    return NowPlayingBarState(
        visible = true,
        channelId = channel?.id,
        localVideoId = external?.localVideoId,
        serverItemId = external?.serverItemId,
        isBrowser = external?.isBrowser == true,
        title = channel?.name ?: external?.title,
        logoUrl = channel?.logoUrl,
        playing = state == PlaybackState.Playing,
        onCar = onCar,
        hasNext = hasNext,
    )
}

/** Feeds the bar shown above the list screens while something keeps playing (on the car). */
class NowPlayingBarViewModel(
    private val session: PlaybackSession,
) : ViewModel() {

    val state: StateFlow<NowPlayingBarState> = combine(
        session.current,
        session.external,
        session.state,
        session.carConnectedState,
        session.hasNext,
    ) { channel, external, state, onCar, hasNext ->
        nowPlayingBar(channel, external, state, onCar, hasNext)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), NowPlayingBarState())

    fun togglePlayPause() = session.togglePlayPause()

    fun next() = session.next()

    fun stop() = session.stop()
}
