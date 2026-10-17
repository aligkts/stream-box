package com.alicious.streambox.player

import kotlin.test.*

class CompatibilityWatchdogTest {
    @Test fun unknownStartupTimesOutAtTwentySecondsWithoutRepeatedBufferingReset() {
        val gate = CompatibilityWatchdog()
        gate.load(100)
        gate.report("buffering", 10_000)
        assertFalse(gate.hasTimedOut(20_099))
        assertTrue(gate.hasTimedOut(20_100))
    }
    @Test fun playingClearsStartupAndAStallGetsAFreshBudget() {
        val gate = CompatibilityWatchdog()
        gate.load(0); gate.report("playing", 1_000)
        assertFalse(gate.hasTimedOut(100_000))
        gate.report("buffering", 100_000)
        assertFalse(gate.hasTimedOut(119_999))
        assertTrue(gate.hasTimedOut(120_000))
    }
    @Test fun explicitPauseDoesNotExpireAndResumeGetsFullBudget() {
        val gate = CompatibilityWatchdog()
        gate.load(0); gate.pause(); gate.report("buffering", 50_000)
        assertFalse(gate.hasTimedOut(100_000))
        gate.resume(100_000)
        assertFalse(gate.hasTimedOut(119_999))
        assertTrue(gate.hasTimedOut(120_000))
    }
    @Test fun stopAndTerminalStatesNeverExpire() {
        for (state in listOf("paused", "ended", "error")) {
            val gate = CompatibilityWatchdog()
            gate.load(0); gate.report(state, 1)
            assertFalse(gate.hasTimedOut(100_000))
        }
        val gate = CompatibilityWatchdog()
        gate.load(0); gate.stop()
        assertFalse(gate.hasTimedOut(100_000))
    }
    @Test fun frozenMediaClockTimesOutEvenWhenNativeStillReportsPlaying() {
        val gate = CompatibilityWatchdog()
        gate.load(0); gate.progress(0, 0); gate.report("playing", 1_000); gate.progress(1_000, 1_000)
        gate.report("playing", 20_999); gate.progress(1_000, 20_999)
        assertFalse(gate.hasTimedOut(20_999))
        gate.report("playing", 21_000)
        assertTrue(gate.hasTimedOut(21_000))
        gate.progress(2_000, 21_001)
        assertFalse(gate.hasTimedOut(21_001))
    }

}
