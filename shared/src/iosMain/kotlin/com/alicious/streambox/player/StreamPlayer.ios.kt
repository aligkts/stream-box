package com.alicious.streambox.player

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import platform.AVFoundation.AVPlayer
import platform.AVFoundation.AVPlayerItem
import platform.AVFoundation.AVPlayerItemStatusFailed
import platform.AVFoundation.AVPlayerItemStatusReadyToPlay
import platform.AVFoundation.AVPlayerItemStatusUnknown
import platform.AVFoundation.AVPlayerTimeControlStatusPlaying
import platform.AVFoundation.AVPlayerTimeControlStatusWaitingToPlayAtSpecifiedRate
import platform.AVFoundation.allowsExternalPlayback
import platform.AVFoundation.currentTime
import platform.AVFoundation.externalPlaybackActive
import platform.AVFoundation.duration
import platform.AVFoundation.seekToTime
import platform.CoreMedia.CMTimeGetSeconds
import platform.CoreMedia.CMTimeMakeWithSeconds
import platform.AVFoundation.currentItem
import platform.AVFoundation.muted
import platform.AVFoundation.pause
import platform.AVFoundation.play
import platform.AVFoundation.replaceCurrentItemWithPlayerItem
import platform.AVFoundation.timeControlStatus
import platform.Foundation.NSURL

actual class StreamPlayerFactory {
    actual fun create(): StreamPlayer = SwitchingStreamPlayer(
        nativeFactory = { IosStreamPlayer() },
        compatibilityFactory = IosCompatibilityPlayback.createPlayer?.let { provider -> { provider() } },
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main),
    )
}

@OptIn(ExperimentalForeignApi::class)
internal class IosStreamPlayer(
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main),
) : StreamPlayer {

    private val _state = MutableStateFlow<PlaybackState>(PlaybackState.Idle)
    override val state: StateFlow<PlaybackState> = _state.asStateFlow()

    val avPlayer: AVPlayer = AVPlayer().also {
        it.muted = false
        it.allowsExternalPlayback = true
    }

    private var lastUrl: String? = null
    private var lastUserAgent: String? = null
    private var pollJob: Job? = null
    private var playbackRequested = false
    private val subtitles = AvLegibleSubtitles { avPlayer.currentItem }

    override val subtitleTracks: StateFlow<List<SubtitleTrack>> get() = subtitles.tracks
    override val selectedSubtitleId: StateFlow<String?> get() = subtitles.selectedId
    override fun selectSubtitle(id: String?) = subtitles.select(id)

    override fun setMedia(url: String, userAgent: String?) {
        lastUrl = url
        lastUserAgent = userAgent
        playbackRequested = true
        _state.value = PlaybackState.Buffering

        preflightErrorKind(url)?.let { kind ->
            stopNativeAttempt()
            _state.value = PlaybackState.Error(if (kind == PlaybackErrorKind.Missing) "Invalid stream URL" else "Unsupported stream type", kind)
            return
        }
        val nsUrl = NSURL.URLWithString(url)
        if (nsUrl == null) {
            stopNativeAttempt()
            _state.value = PlaybackState.Error("Invalid stream URL", PlaybackErrorKind.Missing)
            return
        }

        val item = AVPlayerItem(asset = createStreamAsset(nsUrl, userAgent))
        subtitles.attach(item)
        avPlayer.replaceCurrentItemWithPlayerItem(item)
        avPlayer.muted = false
        avPlayer.play()
        startPolling()
    }

    override fun play() {
        playbackRequested = true
        avPlayer.play()
        updateFromPlayer()
    }

    override fun pause() {
        playbackRequested = false
        avPlayer.pause()
        _state.value = PlaybackState.Paused
    }

    override fun togglePlayPause() {
        if (avPlayer.timeControlStatus == AVPlayerTimeControlStatusPlaying) {
            pause()
        } else {
            play()
        }
    }

    override fun setMuted(muted: Boolean) {
        avPlayer.muted = muted
    }

    override fun isMuted(): Boolean = avPlayer.muted

    override val externalVideoRouteActive: Boolean get() = avPlayer.externalPlaybackActive

    override val pictureInPictureActive: Boolean get() = isIosPipActive(this)

    override fun positionMillis(): Long {
        val seconds = CMTimeGetSeconds(avPlayer.currentTime())
        return if (seconds.isFinite() && seconds > 0) (seconds * 1000).toLong() else 0
    }

    override fun durationMillis(): Long? {
        val item = avPlayer.currentItem ?: return null
        val seconds = CMTimeGetSeconds(item.duration)
        // Live streams report an indefinite (NaN) duration.
        return if (seconds.isFinite() && seconds > 0) (seconds * 1000).toLong() else null
    }

    override fun seekTo(millis: Long) {
        avPlayer.seekToTime(CMTimeMakeWithSeconds(millis / 1000.0, preferredTimescale = 600))
    }

    override fun retry() {
        val url = lastUrl ?: return
        setMedia(url, lastUserAgent)
    }

    override fun release() {
        playbackRequested = false
        pollJob?.cancel()
        avPlayer.pause()
        avPlayer.replaceCurrentItemWithPlayerItem(null)
        subtitles.attach(null)
        _state.value = PlaybackState.Idle
    }

    /** A rejected URL must not leave the previous item playing or polling over the error. */
    private fun stopNativeAttempt() {
        pollJob?.cancel()
        avPlayer.pause()
        avPlayer.replaceCurrentItemWithPlayerItem(null)
        subtitles.attach(null)
    }

    private fun startPolling() {
        pollJob?.cancel()
        pollJob = scope.launch {
            while (isActive) {
                updateFromPlayer()
                delay(250)
            }
        }
    }

    private fun updateFromPlayer() {
        val item = avPlayer.currentItem
        when (item?.status) {
            AVPlayerItemStatusFailed -> {
                _state.value = PlaybackState.Error(
                    item.error?.localizedDescription,
                    classifyNativeError(nativeErrorFacts(item.error, lastHttpStatus(item))),
                )
            }
            AVPlayerItemStatusUnknown -> {
                _state.value = if (playbackRequested) PlaybackState.Buffering else PlaybackState.Paused
            }
            AVPlayerItemStatusReadyToPlay -> {
                subtitles.onReady(item)
                _state.value = if (!playbackRequested) PlaybackState.Paused else when (avPlayer.timeControlStatus) {
                    AVPlayerTimeControlStatusWaitingToPlayAtSpecifiedRate -> PlaybackState.Buffering
                    AVPlayerTimeControlStatusPlaying -> PlaybackState.Playing
                    else -> PlaybackState.Paused
                }
            }
            else -> Unit
        }
    }
}
