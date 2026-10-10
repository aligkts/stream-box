package com.alicious.streambox.carplay

import com.alicious.streambox.analytics.Analytics
import com.alicious.streambox.data.local.DatabaseDriverFactory
import com.alicious.streambox.di.initKoin
import com.alicious.streambox.player.PlaybackSession
import com.alicious.streambox.player.StreamPlayerFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.koin.mp.KoinPlatform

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
        )
        started = true
    }

    val catalog: CarCatalog by lazy {
        ensureStarted()
        CarCatalog(
            repository = KoinPlatform.getKoin().get(),
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Main),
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
}
