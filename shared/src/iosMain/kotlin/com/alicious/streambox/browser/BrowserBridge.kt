package com.alicious.streambox.browser

import com.alicious.streambox.carplay.CarPlayBridge
import com.alicious.streambox.carplay.Cancellable
import com.alicious.streambox.player.PlaybackState
import kotlinx.coroutines.flow.drop
import com.alicious.streambox.domain.browser.BrowserFavorite
import com.alicious.streambox.domain.browser.BrowserFavorites
import com.alicious.streambox.domain.browser.normalizeBrowserUrl
import com.alicious.streambox.player.PlaybackSurface
import kotlinx.coroutines.*
import org.koin.mp.KoinPlatform

/** Phone-only WebKit bridge. No page content, URL, or errors are sent to diagnostics. */
object BrowserBridge {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val favorites: BrowserFavorites get() = KoinPlatform.getKoin().get()
    private val session get() = CarPlayBridge.session
    val carConnected: Boolean get() = session.carConnected

    fun prepare() { session.pause() }

    /** Invalidates pending car transfer on disconnect and page playback when another native source starts. */
    fun observeInterruptions(onInterrupt: () -> Unit): Cancellable {
        val job = scope.launch {
            launch { session.carConnectedState.drop(1).collect { if (!it) onInterrupt() } }
            launch { session.state.collect { if (it == PlaybackState.Playing) onInterrupt() } }
        }
        return Cancellable { job.cancel() }
    }

    fun play(url: String, onCar: Boolean): Boolean {
        val safe = normalizeBrowserUrl(url) ?: return false
        if (onCar && !session.carConnected) return false
        session.watchOnPhone = !onCar
        session.playBrowser(safe, if (onCar) PlaybackSurface.CAR else PlaybackSurface.PHONE)
        return true
    }

    fun load(onResult: (List<BrowserFavorite>) -> Unit) {
        scope.launch {
            val result = try { favorites.all() } catch (e: CancellationException) { throw e } catch (_: Exception) { emptyList() }
            onResult(result)
        }
    }

    fun save(url: String, title: String, onResult: (Boolean) -> Unit) {
        scope.launch {
            val saved = try { favorites.save(url, title) } catch (e: CancellationException) { throw e } catch (_: Exception) { false }
            onResult(saved)
        }
    }

    fun remove(url: String, onResult: (Boolean) -> Unit) {
        scope.launch {
            val removed = try { favorites.remove(url); true } catch (e: CancellationException) { throw e } catch (_: Exception) { false }
            onResult(removed)
        }
    }
}
