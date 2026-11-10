package com.alicious.streambox.presentation.screens.carsetup

import com.alicious.streambox.domain.carsetup.CarSetupStore
import com.alicious.streambox.domain.carsetup.LocationStatus
import com.alicious.streambox.domain.carsetup.PermissionRow
import com.alicious.streambox.fakes.FakeSettingsRepository
import com.alicious.streambox.fakes.RecordingAnalytics
import com.alicious.streambox.platform.CarSetupPlatform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FakeCarSetupPlatform(status: LocationStatus = LocationStatus.NOT_DETERMINED) : CarSetupPlatform {
    override val isSupported = true
    override val locationStatus = MutableStateFlow(status)
    var requests = 0
    var settingsOpened = 0
    var networkAsks = 0
    override fun requestLocation() { requests++ }
    override fun openAppSettings() { settingsOpened++ }
    override fun askLocalNetwork() { networkAsks++ }
}

@OptIn(ExperimentalCoroutinesApi::class)
class CarSetupViewModelTest {
    private val settings = FakeSettingsRepository()
    private val store = CarSetupStore(settings)
    private val platform = FakeCarSetupPlatform(LocationStatus.DENIED)
    private val analytics = RecordingAnalytics()

    @BeforeTest fun setUp() { Dispatchers.setMain(UnconfinedTestDispatcher()) }
    @AfterTest fun tearDown() { Dispatchers.resetMain() }

    private fun viewModel() = CarSetupViewModel(store = store, platform = platform, analytics = analytics)

    @Test fun rowsFollowStatusAndFlag() = runTest {
        store.load()
        val vm = viewModel()
        assertEquals(CarSetupUi(PermissionRow.OPEN_SETTINGS, PermissionRow.ALLOW), vm.ui.value)
        platform.locationStatus.value = LocationStatus.GRANTED
        store.markLocalNetworkAsked()
        assertEquals(CarSetupUi(PermissionRow.GRANTED, PermissionRow.ASKED), vm.ui.value)
    }

    @Test fun allowLocationCallsPlatform() {
        viewModel().allowLocation()
        assertEquals(1, platform.requests)
    }

    @Test fun openSettingsCallsPlatform() {
        viewModel().openSettings()
        assertEquals(1, platform.settingsOpened)
    }

    @Test fun allowLocalNetworkAsksAndMarks() {
        viewModel().allowLocalNetwork()
        assertEquals(1, platform.networkAsks)
        assertTrue(store.localNetworkAsked.value)
        assertEquals("true", settings.values["local_network_asked"])
    }

    @Test fun openingMarksShownSoBackGestureCounts() {
        viewModel()
        assertEquals(true, store.shown.value)
        assertEquals("true", settings.values["car_setup_shown"])
    }

    @Test fun dismissMarksShown() {
        viewModel().dismiss()
        assertEquals(true, store.shown.value)
        assertTrue(analytics.events.contains("car_setup_done" to emptyMap()))
    }

    @Test fun initTracksShown() {
        viewModel()
        assertTrue(analytics.events.contains("car_setup_shown" to emptyMap()))
    }
}
