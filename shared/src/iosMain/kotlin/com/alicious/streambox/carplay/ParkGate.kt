package com.alicious.streambox.carplay

/**
 * Decides whether video may be shown on the car display. It errs on the safe side: without
 * location permission, without recent speed readings, or while the car limits its interface,
 * video stays off and playback continues as audio.
 *
 * A single reading above [movingSpeed] (m/s) counts as moving at once; returning to parked needs
 * [parkedSamplesRequired] consecutive slow readings. Readings older than [staleAfterMillis] are
 * not trusted.
 */
class ParkGate(
    private val movingSpeed: Double = 3.0,
    private val parkedSamplesRequired: Int = 3,
    private val staleAfterMillis: Long = 15_000,
) {
    private var authorized = false
    private var limitedUserInterface = false
    private var slowSamples = 0
    private var lastSampleAt: Long? = null

    fun onAuthorization(granted: Boolean) {
        if (!granted || !authorized) reset()
        authorized = granted
    }

    /** [metersPerSecond] below zero means the reading has no valid speed. */
    fun onSpeed(metersPerSecond: Double, atMillis: Long) {
        if (metersPerSecond < 0) {
            slowSamples = 0
            return
        }
        lastSampleAt = atMillis
        slowSamples = if (metersPerSecond > movingSpeed) 0 else slowSamples + 1
    }

    fun onLimitedUserInterface(limited: Boolean) {
        limitedUserInterface = limited
    }

    fun videoAllowed(nowMillis: Long): Boolean {
        val last = lastSampleAt ?: return false
        return authorized &&
            !limitedUserInterface &&
            slowSamples >= parkedSamplesRequired &&
            nowMillis - last <= staleAfterMillis
    }

    private fun reset() {
        slowSamples = 0
        lastSampleAt = null
    }
}
