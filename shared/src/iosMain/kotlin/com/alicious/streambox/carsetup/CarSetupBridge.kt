package com.alicious.streambox.carsetup

import com.alicious.streambox.domain.carsetup.CarSetupStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.koin.mp.KoinPlatform

/** Swift access to the car setup flags (car Cast tabs, phone Cast screen hook). */
object CarSetupBridge {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val store: CarSetupStore get() = KoinPlatform.getKoin().get()

    /** Whether iOS has been asked for local network access from the phone (or was before this flag existed). */
    val localNetworkAsked: Boolean get() = store.localNetworkAsked.value

    fun markLocalNetworkAsked() {
        scope.launch { store.markLocalNetworkAsked() }
    }
}
