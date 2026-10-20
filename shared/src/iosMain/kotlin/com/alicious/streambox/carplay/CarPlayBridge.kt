package com.alicious.streambox.carplay

import com.alicious.streambox.analytics.Analytics
import com.alicious.streambox.analytics.AnalyticsEvents
import com.alicious.streambox.data.local.DatabaseDriverFactory
import com.alicious.streambox.di.initKoin
import com.alicious.streambox.domain.playlist.ChannelHealthMonitor
import com.alicious.streambox.domain.repository.ChannelHealthRepository
import com.alicious.streambox.domain.repository.SettingsRepository
import com.alicious.streambox.domain.search.SearchCatalog
import com.alicious.streambox.platform.KeychainSecretStore
import com.alicious.streambox.player.PlaybackSession
import com.alicious.streambox.player.IosStreamPlayer
import com.alicious.streambox.player.SwitchingStreamPlayer
import com.alicious.streambox.player.PlaybackSurface
import com.alicious.streambox.player.StreamPlayerFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import org.koin.mp.KoinPlatform
import platform.AVFoundation.AVPlayer
import platform.UIKit.UIView
import com.alicious.streambox.player.IosCompatibilityPlayer

/**
 * Entry point for the Swift side. The app can be launched straight onto the car display
 * without the phone UI ever being created, so dependency setup must not live in the
 * Compose view controller.
 */
object CarPlayBridge {
    private var started = false

    /** Idempotent; safe to call from any scene before touching [catalog] or [session]. */
    fun ensureStarted() {
        if (started) return
        initKoin(
            driverFactory = DatabaseDriverFactory(),
            playerFactory = StreamPlayerFactory(),
            secretStore = KeychainSecretStore(),
        )
        started = true
        KoinPlatform.getKoin().get<ChannelHealthMonitor>().requestCheck()
    }

    val catalog: CarCatalog by lazy {
        ensureStarted()
        val koin = KoinPlatform.getKoin()
        CarCatalog(
            repository = koin.get(),
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Main),
            hiddenIds = combine(
                koin.get<ChannelHealthRepository>().observeUnavailableIds(),
                koin.get<SettingsRepository>().observeHideUnavailable(),
            ) { unavailable, hide -> if (hide) unavailable else emptySet() },
            localVideos = koin.get(),
        )
    }

    val playback: CarPlayback by lazy {
        ensureStarted()
        CarPlayback(
            session = KoinPlatform.getKoin().get(),
            repository = KoinPlatform.getKoin().get(),
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Main),
        )
    }

    /** Jellyfin/Emby browsing and playback for the car window's Library tab. */
    val library: CarLibrary by lazy {
        ensureStarted()
        val koin = KoinPlatform.getKoin()
        CarLibrary(
            sources = koin.get(),
            session = koin.get(),
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Main),
        )
    }

    /** Car window search (channel names and own videos); the grid that feeds it types only while parked. */
    val search: CarSearch by lazy {
        ensureStarted()
        val koin = KoinPlatform.getKoin()
        CarSearch(
            catalog = koin.get<SearchCatalog>(),
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Main),
            analytics = koin.get(),
        )
    }

    val session: PlaybackSession
        get() {
            ensureStarted()
            return KoinPlatform.getKoin().get()
        }

    val analytics: Analytics
        get() {
            ensureStarted()
            return KoinPlatform.getKoin().get()
        }

    /** Starts a channel from the car and records which tab it came from. */
    fun playFromCar(channelId: String, queue: List<String>, source: String, videoSupported: Boolean) {
        analytics.track(
            AnalyticsEvents.CARPLAY_PLAY_STARTED,
            mapOf(
                AnalyticsEvents.PARAM_SOURCE to source,
                AnalyticsEvents.PARAM_VIDEO_SUPPORTED to videoSupported.toString(),
            ),
        )
        session.play(channelId, queue, PlaybackSurface.CAR)
    }

    fun playLocalVideoFromCar(videoId: String) {
        analytics.track(
            AnalyticsEvents.CARPLAY_PLAY_STARTED,
            mapOf(AnalyticsEvents.PARAM_SOURCE to "videos"),
        )
        session.playLocalVideo(videoId, PlaybackSurface.CAR)
    }

    fun carConnected(videoSupported: Boolean) {
        session.carConnected = true
        analytics.track(
            AnalyticsEvents.CARPLAY_CONNECTED,
            mapOf(AnalyticsEvents.PARAM_VIDEO_SUPPORTED to videoSupported.toString()),
        )
    }

    /** The AVPlayer behind the shared session, for drawing video in the car window. */
    fun currentAVPlayer(): AVPlayer? {
        val player = session.activePlayerOrNull ?: return null
        val backend = (player as? SwitchingStreamPlayer)?.renderPlayer ?: player
        return (backend as? IosStreamPlayer)?.avPlayer
    }

    /** One drawable: the phone stays a remote while this car-owned backend is active. */
    fun currentCompatibilityView(): UIView? {
        val wrapper = session.activePlayerOrNull as? SwitchingStreamPlayer ?: return null
        return (wrapper.renderPlayer as? IosCompatibilityPlayer)?.videoView
    }

    /**
     * Live Activity play/pause button (iOS 17+): [playing] is the state the user asked for. Main thread.
     * False when nothing is loaded (for example a card left over from an earlier process), so the caller ends it.
     */
    fun liveActivitySetPlaying(playing: Boolean): Boolean {
        if (session.activePlayerOrNull == null) return false
        session.setPlaying(playing)
        return true
    }

    /** Live Activity stop button (iOS 17+). Main thread. */
    fun liveActivityStop() {
        session.stop()
    }

    fun carDisconnected() {
        session.carConnected = false
    }
}
