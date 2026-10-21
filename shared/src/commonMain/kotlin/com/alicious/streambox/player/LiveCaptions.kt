package com.alicious.streambox.player

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Optional iOS hook; Android remains unavailable. No audio or text crosses into diagnostics. */
object LiveCaptionPlatform {
    var start: ((locale: String, token: String) -> Unit)? = null
    var stop: (() -> Unit)? = null
    var supportedLocales: List<String> = emptyList()
    val isSupported: Boolean get() = start != null
}

enum class LiveCaptionStatus { Off, Starting, Running, Unavailable, PermissionDenied, ModelUnavailable, PremiumRequired }
data class LiveCaptionState(
    val status: LiveCaptionStatus = LiveCaptionStatus.Off,
    val locale: String = "en-US",
    val text: String? = null,
) {
    val active: Boolean get() = status == LiveCaptionStatus.Starting || status == LiveCaptionStatus.Running
}

/** Main-thread state machine; tokens make delayed authorization/results harmless after invalidation. */
class LiveCaptionController(
    private val start: ((String, String) -> Unit)? = LiveCaptionPlatform.start,
    private val stop: () -> Unit = { LiveCaptionPlatform.stop?.invoke() },
    private val onChanged: () -> Unit = {},
) {
    private val mutable = MutableStateFlow(LiveCaptionState())
    val state = mutable.asStateFlow()
    private var generation = 0L
    private var token: String? = null
    fun start(locale: String, eligible: Boolean): Boolean {
        stop()
        if (!eligible || start == null || locale !in listOf("en-US", "tr-TR")) {
            publish(LiveCaptionState(LiveCaptionStatus.Unavailable, locale = locale))
            return false
        }
        val next = (++generation).toString()
        token = next
        publish(LiveCaptionState(LiveCaptionStatus.Starting, locale))
        start.invoke(locale, next)
        return true
    }
    fun report(token: String, status: LiveCaptionStatus, text: String?) {
        if (this.token != token) return
        if (status != LiveCaptionStatus.Starting && status != LiveCaptionStatus.Running) {
            this.token = null; generation++; stop.invoke()
        }
        val bounded = if (status == LiveCaptionStatus.Running) text?.split(Regex("\\s+"))
            ?.filter { it.isNotEmpty() }?.joinToString(" ")?.takeLast(160)?.trim()?.takeIf { it.isNotEmpty() } else null
        publish(mutable.value.copy(status = status, text = bounded))
    }
    fun stop() {
        val wasActive = token != null
        token = null; generation++
        if (wasActive) stop.invoke()
        publish(mutable.value.copy(status = LiveCaptionStatus.Off, text = null))
    }
    private fun publish(value: LiveCaptionState) { mutable.value = value; onChanged() }
}
