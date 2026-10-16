package com.alicious.streambox.carplay

import kotlin.test.Test
import kotlin.test.assertNull
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Video on the car display is allowed only when the car is known to be parked. */
class ParkGateTest {

    private fun gate() = ParkGate(movingSpeed = 3.0, parkedSamplesRequired = 3, staleAfterMillis = 15_000)

    private fun ParkGate.parkedAt(start: Long): Long {
        onSpeed(0.0, start)
        onSpeed(0.2, start + 1_000)
        onSpeed(0.0, start + 2_000)
        return start + 2_000
    }

    @Test
    fun noPermission_blocksVideo() {
        val g = gate()
        val t = g.parkedAt(0)
        g.onAuthorization(granted = false)
        assertFalse(g.videoAllowed(t))
    }

    @Test
    fun unknownPermission_blocksVideo() {
        val g = gate()
        assertFalse(g.videoAllowed(0))
        val t = g.parkedAt(0)
        assertFalse(g.videoAllowed(t))
    }

    @Test
    fun threeSlowSamples_allowVideo() {
        val g = gate()
        g.onAuthorization(granted = true)
        val t = g.parkedAt(0)
        assertTrue(g.videoAllowed(t))
    }

    @Test
    fun twoSlowSamples_areNotEnough() {
        val g = gate()
        g.onAuthorization(granted = true)
        g.onSpeed(0.0, 0)
        g.onSpeed(0.0, 1_000)
        assertFalse(g.videoAllowed(1_000))
    }

    @Test
    fun oneFastSample_blocksVideoImmediately() {
        val g = gate()
        g.onAuthorization(granted = true)
        val t = g.parkedAt(0)
        g.onSpeed(5.0, t + 1_000)
        assertFalse(g.videoAllowed(t + 1_000))
    }

    @Test
    fun afterMoving_needsThreeSlowSamplesAgain() {
        val g = gate()
        g.onAuthorization(granted = true)
        g.onSpeed(10.0, 0)
        g.onSpeed(0.0, 1_000)
        g.onSpeed(0.0, 2_000)
        assertFalse(g.videoAllowed(2_000))
        g.onSpeed(0.0, 3_000)
        assertTrue(g.videoAllowed(3_000))
    }

    @Test
    fun invalidSpeed_isIgnoredButDoesNotCountAsParked() {
        val g = gate()
        g.onAuthorization(granted = true)
        g.onSpeed(0.0, 0)
        g.onSpeed(-1.0, 1_000)
        g.onSpeed(0.0, 2_000)
        assertFalse(g.videoAllowed(2_000))
        g.onSpeed(0.0, 3_000)
        assertFalse(g.videoAllowed(3_000))
        g.onSpeed(0.0, 4_000)
        assertTrue(g.videoAllowed(4_000))
    }

    @Test
    fun staleData_blocksVideo() {
        val g = gate()
        g.onAuthorization(granted = true)
        val t = g.parkedAt(0)
        assertTrue(g.videoAllowed(t + 14_000))
        assertFalse(g.videoAllowed(t + 15_001))
    }

    @Test
    fun carLimitingTheInterface_blocksVideo() {
        val g = gate()
        g.onAuthorization(granted = true)
        val t = g.parkedAt(0)
        g.onLimitedUserInterface(limited = true)
        assertFalse(g.videoAllowed(t))
        g.onLimitedUserInterface(limited = false)
        assertTrue(g.videoAllowed(t))
    }

    @Test
    fun revokingPermission_blocksVideoAndResets() {
        val g = gate()
        g.onAuthorization(granted = true)
        val t = g.parkedAt(0)
        g.onAuthorization(granted = false)
        g.onAuthorization(granted = true)
        assertFalse(g.videoAllowed(t))
    }

    @Test
    fun blockReasonTellsWhatIsMissing() {
        val g = gate()
        assertEquals(VideoBlock.NO_PERMISSION, g.videoBlock(0))
        g.onAuthorization(granted = true)
        assertEquals(VideoBlock.NO_LOCATION, g.videoBlock(0))
        g.onSpeed(metersPerSecond = 20.0, atMillis = 0)
        assertEquals(VideoBlock.MOVING, g.videoBlock(0))
        assertEquals(VideoBlock.NO_LOCATION, g.videoBlock(60_000))
        val t = g.parkedAt(1_000)
        assertNull(g.videoBlock(t))
        g.onLimitedUserInterface(limited = true)
        assertEquals(VideoBlock.CAR_LIMITED, g.videoBlock(t))
    }
}
