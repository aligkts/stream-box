package com.alicious.streambox.player

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import com.alicious.streambox.platform.isLocalVideoFileUrl
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

actual class StreamPlayerFactory(
    private val context: Context,
) {
    actual fun create(): StreamPlayer = AndroidStreamPlayer(context.applicationContext)
}

@OptIn(UnstableApi::class)
internal class AndroidStreamPlayer(
    context: Context,
) : StreamPlayer {

    private val appContext = context

    private val _state = MutableStateFlow<PlaybackState>(PlaybackState.Idle)
    override val state: StateFlow<PlaybackState> = _state.asStateFlow()

    private val _subtitleTracks = MutableStateFlow<List<SubtitleTrack>>(emptyList())
    override val subtitleTracks: StateFlow<List<SubtitleTrack>> = _subtitleTracks.asStateFlow()
    private val _selectedSubtitleId = MutableStateFlow<String?>(null)
    override val selectedSubtitleId: StateFlow<String?> = _selectedSubtitleId.asStateFlow()
    private var released = false

    private var lastUrl: String? = null
    private var lastUserAgent: String? = null
    /** Set while the current URL was refused before loading, so the stopped player cannot overwrite the error. */
    private var refused = false

    val exoPlayer: ExoPlayer = ExoPlayer.Builder(context).build().also { player ->
        player.addListener(
            object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    updateState(player)
                }

                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    updateState(player)
                }

                override fun onTracksChanged(tracks: Tracks) {
                    // Read back what the engine applied; never publish a selection optimistically.
                    publishSubtitles(player.currentTracks)
                }

                override fun onPlayerError(error: PlaybackException) {
                    _state.value = PlaybackState.Error(error.message ?: error.errorCodeName)
                }
            },
        )
        player.playWhenReady = true
    }

    override fun setMedia(url: String, userAgent: String?) {
        lastUrl = url
        lastUserAgent = userAgent
        _state.value = PlaybackState.Buffering
        // New media follows the engine default: drop the previous media's text choice and its tracks.
        exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .build()
        clearSubtitles()

        // Channels and casts are limited to http(s); file:// only plays one of the user's own videos in
        // filesDir/Videos. http(s) playlists can no longer pull file:/content:/asset: segment or key URIs,
        // because DefaultHttpDataSource refuses non-HTTP schemes.
        refused = false
        val isLocal = isLocalVideoFileUrl(url)
        streamSchemeErrorKind(url, isLocalVideo = isLocal)?.let { kind ->
            refused = true
            exoPlayer.stop()
            exoPlayer.clearMediaItems()
            _state.value = PlaybackState.Error(
                if (kind == PlaybackErrorKind.Missing) "Invalid stream URL" else "Unsupported stream type",
                kind,
            )
            return
        }

        val httpFactory = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(20_000)
            .setReadTimeoutMs(20_000)
            .apply {
                val ua = userAgent?.trim()?.takeIf { it.isNotEmpty() }
                if (ua != null) setUserAgent(ua)
            }
        // DefaultDataSource (file://, content://, asset://) only for the user's own videos.
        val dataSourceFactory: DataSource.Factory = when (streamDataSourceKind(isLocal)) {
            StreamDataSourceKind.HttpOnly -> httpFactory
            StreamDataSourceKind.LocalFile -> DefaultDataSource.Factory(appContext, httpFactory)
        }

        val mediaItem = MediaItem.fromUri(url)
        val mediaSource = if (url.contains(".m3u8", ignoreCase = true)) {
            HlsMediaSource.Factory(dataSourceFactory).createMediaSource(mediaItem)
        } else {
            ProgressiveMediaSource.Factory(dataSourceFactory).createMediaSource(mediaItem)
        }

        exoPlayer.setMediaSource(mediaSource)
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
    }

    override fun play() {
        exoPlayer.playWhenReady = true
        exoPlayer.play()
    }

    override fun pause() {
        exoPlayer.playWhenReady = false
        exoPlayer.pause()
    }

    override fun togglePlayPause() {
        if (exoPlayer.isPlaying) pause() else play()
    }

    override fun setMuted(muted: Boolean) {
        exoPlayer.volume = if (muted) 0f else 1f
    }

    override fun isMuted(): Boolean = exoPlayer.volume <= 0.001f

    override fun positionMillis(): Long = exoPlayer.currentPosition.coerceAtLeast(0)

    override fun durationMillis(): Long? =
        exoPlayer.duration.takeIf { it != androidx.media3.common.C.TIME_UNSET && it > 0 && !exoPlayer.isCurrentMediaItemLive }

    override fun seekTo(millis: Long) {
        exoPlayer.seekTo(millis)
    }

    override fun retry() {
        val url = lastUrl ?: return
        setMedia(url, lastUserAgent)
    }

    override fun release() {
        released = true
        exoPlayer.release()
        clearSubtitles()
        _state.value = PlaybackState.Idle
    }

    override fun selectSubtitle(id: String?) {
        if (released) return
        val params = exoPlayer.trackSelectionParameters.buildUpon()
        if (id == null) {
            params.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
        } else {
            val (g, i) = parseExoSubtitleId(id) ?: return
            val group = exoPlayer.currentTracks.groups.getOrNull(g) ?: return
            if (group.type != C.TRACK_TYPE_TEXT || i >= group.length || !group.isTrackSupported(i)) return
            params.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, i))
        }
        exoPlayer.trackSelectionParameters = params.build()
        // The selection is published from onTracksChanged once the engine has applied it.
    }

    private fun publishSubtitles(tracks: Tracks) {
        if (released) return
        val infos = buildList {
            tracks.groups.forEachIndexed { g, group ->
                if (group.type != C.TRACK_TYPE_TEXT) return@forEachIndexed
                for (i in 0 until group.length) {
                    val format = group.getTrackFormat(i)
                    add(
                        ExoTextTrackInfo(
                            groupIndex = g,
                            trackIndex = i,
                            label = format.label,
                            language = format.language,
                            supported = group.isTrackSupported(i),
                            selected = group.isTrackSelected(i),
                        ),
                    )
                }
            }
        }
        val list = exoSubtitleTracks(infos)
        _subtitleTracks.value = list.tracks
        _selectedSubtitleId.value = list.selectedId
    }

    private fun clearSubtitles() {
        _subtitleTracks.value = emptyList()
        _selectedSubtitleId.value = null
    }

    private fun updateState(player: ExoPlayer) {
        if (refused) return
        _state.value = when {
            player.playerError != null ->
                PlaybackState.Error(player.playerError?.message)
            player.playbackState == Player.STATE_BUFFERING ->
                PlaybackState.Buffering
            player.playbackState == Player.STATE_ENDED ->
                PlaybackState.Ended
            player.playbackState == Player.STATE_READY && player.isPlaying ->
                PlaybackState.Playing
            player.playbackState == Player.STATE_READY ->
                PlaybackState.Paused
            player.playbackState == Player.STATE_IDLE ->
                PlaybackState.Idle
            else ->
                PlaybackState.Ready
        }
    }
}
