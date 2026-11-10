package com.alicious.streambox.domain.carsetup

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CarSetupPolicyTest {
    @Test fun showsForNewOrExistingUserOnceIdle() {
        assertTrue(CarSetupPolicy.shouldAutoShow(supported = true, onboardingCompleted = true, alreadyShown = false, playbackIdle = true))
    }

    @Test fun neverOnUnsupportedPlatform() {
        assertFalse(CarSetupPolicy.shouldAutoShow(supported = false, onboardingCompleted = true, alreadyShown = false, playbackIdle = true))
    }

    @Test fun waitsForOnboarding() {
        assertFalse(CarSetupPolicy.shouldAutoShow(supported = true, onboardingCompleted = false, alreadyShown = false, playbackIdle = true))
    }

    @Test fun notAgainAfterShown() {
        assertFalse(CarSetupPolicy.shouldAutoShow(supported = true, onboardingCompleted = true, alreadyShown = true, playbackIdle = true))
    }

    @Test fun waitsWhilePlaying() {
        assertFalse(CarSetupPolicy.shouldAutoShow(supported = true, onboardingCompleted = true, alreadyShown = false, playbackIdle = false))
    }

    @Test fun locationRows() {
        assertEquals(PermissionRow.ALLOW, CarSetupPolicy.locationRow(LocationStatus.NOT_DETERMINED))
        assertEquals(PermissionRow.GRANTED, CarSetupPolicy.locationRow(LocationStatus.GRANTED))
        assertEquals(PermissionRow.OPEN_SETTINGS, CarSetupPolicy.locationRow(LocationStatus.DENIED))
    }

    @Test fun localNetworkRows() {
        assertEquals(PermissionRow.ALLOW, CarSetupPolicy.localNetworkRow(asked = false))
        assertEquals(PermissionRow.ASKED, CarSetupPolicy.localNetworkRow(asked = true))
    }
}
