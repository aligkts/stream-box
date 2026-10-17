package com.alicious.streambox.player

/** Waiting budget using the caller's monotonic clock. Explicit pause suspends the budget. */
class CompatibilityWatchdog(private val timeoutMillis: Long = 20_000) {
    private var waitingSince: Long? = null
    private var requested = false
    private var lastProgressAt: Long? = null
    private var lastPosition: Long? = null

    fun load(nowMillis: Long) { requested = true; waitingSince = nowMillis; lastProgressAt = null; lastPosition = null }
    fun report(state: String, nowMillis: Long) {
        when (state) {
            "playing" -> waitingSince = null
            "paused", "ended", "error" -> { waitingSince = null; lastProgressAt = null; lastPosition = null }
            "buffering" -> if (requested && waitingSince == null) waitingSince = nowMillis
        }
    }
    fun progress(positionMillis: Long, nowMillis: Long) {
        if (!requested || positionMillis < 0) return
        val previous = lastPosition
        lastPosition = positionMillis
        // Only trust a clock after observing it advance; unknown live clocks are not stalled clocks.
        if (previous != null && previous != positionMillis) {
            lastProgressAt = nowMillis
            waitingSince = null
        }
    }
    fun pause() { requested = false; waitingSince = null; lastProgressAt = null; lastPosition = null }
    fun resume(nowMillis: Long) = load(nowMillis)
    fun stop() = pause()
    fun hasTimedOut(nowMillis: Long): Boolean =
        requested && listOfNotNull(waitingSince, lastProgressAt).minOrNull()
            ?.let { nowMillis - it >= timeoutMillis } == true
}
