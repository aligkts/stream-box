package com.alicious.streambox.dlna

import com.alicious.streambox.fakes.FakeSettingsRepository
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CastQuotaTest {

    private val settings = FakeSettingsRepository()
    private var premium = false
    private val quota = CastQuota(settings) { premium }

    @Test
    fun freshInstall_canStartCast() = runTest {
        assertTrue(quota.canStartCast())
        assertEquals(0, quota.successCount())
    }

    @Test
    fun nineSuccesses_stillAllowed() = runTest {
        repeat(9) { quota.recordSuccess() }
        assertEquals(9, quota.successCount())
        assertTrue(quota.canStartCast())
    }

    @Test
    fun tenSuccesses_blocksNext() = runTest {
        repeat(10) { quota.recordSuccess() }
        assertFalse(quota.canStartCast())
    }

    @Test
    fun premium_neverBlocked() = runTest {
        repeat(25) { quota.recordSuccess() }
        premium = true
        assertTrue(quota.canStartCast())
    }

    @Test
    fun corruptStoredValue_isTreatedAsZero() = runTest {
        settings.setValue(CastQuota.KEY, "abc")
        assertEquals(0, quota.successCount())
        assertTrue(quota.canStartCast())
    }

    @Test
    fun negativeStoredValue_isTreatedAsZero() = runTest {
        settings.setValue(CastQuota.KEY, "-4")
        assertEquals(0, quota.successCount())
    }

    @Test
    fun remainingFreeCasts_countsDownAndIsUnlimitedWithPremium() = runTest {
        assertEquals(10, quota.remainingFreeCasts())
        repeat(12) { quota.recordSuccess() }
        assertEquals(0, quota.remainingFreeCasts())
        premium = true
        assertEquals(null, quota.remainingFreeCasts())
    }
}
