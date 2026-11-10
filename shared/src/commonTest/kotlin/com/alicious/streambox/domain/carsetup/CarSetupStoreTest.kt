package com.alicious.streambox.domain.carsetup

import com.alicious.streambox.dlna.DlnaKeys
import com.alicious.streambox.fakes.FakeSettingsRepository
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CarSetupStoreTest {
    @Test fun shownIsNullUntilLoaded() = runTest {
        val store = CarSetupStore(FakeSettingsRepository())
        assertNull(store.shown.value)
        store.load()
        assertEquals(false, store.shown.value)
    }

    @Test fun markShownPersists() = runTest {
        val settings = FakeSettingsRepository()
        CarSetupStore(settings).apply { load(); markShown() }
        assertEquals("true", settings.values["car_setup_shown"])
        val reloaded = CarSetupStore(settings).apply { load() }
        assertEquals(true, reloaded.shown.value)
    }

    @Test fun markLocalNetworkAskedPersists() = runTest {
        val settings = FakeSettingsRepository()
        val store = CarSetupStore(settings).apply { load() }
        store.markLocalNetworkAsked()
        assertEquals("true", settings.values["local_network_asked"])
        assertTrue(store.localNetworkAsked.value)
    }

    @Test fun migrationSetsAskedWhenReceiverRanBefore() = runTest {
        val settings = FakeSettingsRepository().apply { values[DlnaKeys.UDN] = "1111-2222" }
        val store = CarSetupStore(settings).apply { load() }
        assertTrue(store.localNetworkAsked.value)
        assertEquals("true", settings.values["local_network_asked"])
    }

    @Test fun noMigrationWithoutDeviceId() = runTest {
        val settings = FakeSettingsRepository()
        val store = CarSetupStore(settings).apply { load() }
        assertFalse(store.localNetworkAsked.value)
        assertNull(settings.values["local_network_asked"])
    }
}
