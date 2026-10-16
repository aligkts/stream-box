package com.alicious.streambox.dlna

import com.alicious.streambox.carplay.Cancellable
import com.alicious.streambox.carplay.CarPlayBridge
import com.alicious.streambox.domain.repository.SettingsRepository
import com.alicious.streambox.util.randomId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.koin.mp.KoinPlatform

/**
 * Callback API for the Swift socket layer. Swift owns the sockets and calls in on the main
 * queue; all protocol decisions are made by the shared code behind this object.
 */
object DlnaBridge {
    private const val KEY_UDN = "dlna_udn"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var device: DlnaDevice? = null

    private val renderer: DlnaRenderer by lazy {
        CarPlayBridge.ensureStarted()
        KoinPlatform.getKoin().get()
    }
    private val router by lazy {
        DlnaHttpRouter(renderer) { device ?: error("DLNA device not configured") }
    }

    /** [baseUrl] is "http://<ip>:<port>". The device id is created once and kept across launches. */
    fun configure(baseUrl: String, completion: () -> Unit) {
        scope.launch {
            CarPlayBridge.ensureStarted()
            val settings: SettingsRepository = KoinPlatform.getKoin().get()
            val udn = settings.getValue(KEY_UDN) ?: randomId().also { settings.setValue(KEY_UDN, it) }
            device = DlnaDevice(udn = udn, baseUrl = baseUrl)
            completion()
        }
    }

    /**
     * [baseUrl] is this phone's address on the network the search arrived from. A phone can be on
     * several local networks at once (car link, hotspot, home Wi-Fi), and each sender must be told
     * the address it can reach.
     */
    fun handleSearch(datagram: String, baseUrl: String): List<String> {
        val current = device ?: return emptyList()
        val search = SsdpMessages.parseSearch(datagram) ?: return emptyList()
        return SsdpMessages.searchResponses(search, current.copy(baseUrl = baseUrl))
    }

    /** Announcements for one network, carrying this phone's address on it. */
    fun aliveMessages(baseUrl: String): List<String> =
        device?.let { SsdpMessages.notifyAlive(it.copy(baseUrl = baseUrl)) }.orEmpty()

    fun byeByeMessages(): List<String> = device?.let(SsdpMessages::notifyByeBye).orEmpty()

    fun handleHttp(
        method: String,
        path: String,
        headers: Map<String, String>,
        body: String,
        completion: (Int, Map<String, String>, String) -> Unit,
    ) {
        scope.launch {
            val response = if (device == null) {
                DlnaHttpResponse(503)
            } else {
                runCatching { router.handle(DlnaHttpRequest(method, path, headers, body)) }
                    .getOrElse { DlnaHttpResponse(500) }
            }
            completion(response.status, response.headers, response.body)
        }
    }

    /** [onChange] receives "waiting", "receiving" or "quotaExceeded", plus the title when receiving. */
    fun observeStatus(onChange: (String, String?) -> Unit): Cancellable {
        val job = scope.launch {
            renderer.status.collect { status ->
                when (status) {
                    DlnaStatus.Waiting -> onChange("waiting", null)
                    is DlnaStatus.Receiving -> onChange("receiving", status.title)
                    DlnaStatus.QuotaExceeded -> onChange("quotaExceeded", null)
                }
            }
        }
        return Cancellable { job.cancel() }
    }

    fun reset() {
        device = null
        renderer.reset()
    }
}
