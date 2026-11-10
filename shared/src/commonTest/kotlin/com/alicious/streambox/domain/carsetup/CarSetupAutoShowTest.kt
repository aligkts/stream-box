package com.alicious.streambox.domain.carsetup

import com.alicious.streambox.fakes.FakeSettingsRepository
import com.alicious.streambox.presentation.screens.carsetup.FakeCarSetupPlatform
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CarSetupAutoShowTest {
    private val store = CarSetupStore(FakeSettingsRepository())
    private val onboarding = MutableStateFlow(true)
    private val idle = MutableStateFlow(true)
    private fun show() = carSetupAutoShow(FakeCarSetupPlatform(), store, onboarding, idle)

    @Test fun showCarSetupFalseUntilFlagsLoaded() = runTest {
        assertFalse(show().first())
    }

    @Test fun showCarSetupTrueWhenIdleAndNotShown() = runTest {
        store.load()
        assertTrue(show().first())
    }

    @Test fun showCarSetupFalseWhilePlaying() = runTest {
        store.load()
        idle.value = false
        assertFalse(show().first())
    }

    @Test fun showCarSetupFalseAfterShown() = runTest {
        store.load()
        store.markShown()
        assertFalse(show().first())
    }
}
