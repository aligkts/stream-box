package com.alicious.streambox.domain.playlist

import com.alicious.streambox.fakes.FakeSettingsRepository
import kotlinx.coroutines.*
import com.alicious.streambox.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.*
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class StartupPlaylistRefreshTest {
    @Test fun disabledAndRepeatedCallsNeverFetch() = runTest {
        val settings = FakeSettingsRepository()
        var calls = 0
        val startup = StartupPlaylistRefresh(settings, MutableStateFlow(true), { calls++; RefreshAllResult.Success(1) })
        startup.runOnce()
        settings.setRefreshOnOpen(true)
        startup.runOnce()
        assertEquals(0, calls)
    }
    @Test fun onboardingMustAlreadyBeCompletedBeforeAutomaticRefresh() = runTest {
        val base = FakeSettingsRepository().apply { setRefreshOnOpen(true) }
        val settings = object : SettingsRepository by base {
            override fun observeOnboardingCompleted() = flowOf(false)
        }
        var calls = 0
        StartupPlaylistRefresh(settings, MutableStateFlow(true), { calls++; RefreshAllResult.Empty }).runOnce()
        assertEquals(0, calls)
    }
    @Test fun waitsForIdleAndRunsOnlyOnce() = runTest {
        val settings = FakeSettingsRepository().apply { setRefreshOnOpen(true) }
        val idle = MutableStateFlow(false)
        var calls = 0
        val startup = StartupPlaylistRefresh(settings, idle, { calls++; RefreshAllResult.Success(2) })
        val job = launch { startup.runOnce() }
        runCurrent()
        assertEquals(StartupRefreshState.WaitingForPlayback, startup.state.value)
        startup.runOnce()
        assertEquals(0, calls)
        idle.value = true; job.join()
        assertEquals(1, calls)
        assertEquals(StartupRefreshState.Updated(2), startup.state.value)
    }
    @Test fun disablingWhileWaitingCancelsPendingFetch() = runTest {
        val settings = FakeSettingsRepository().apply { setRefreshOnOpen(true) }
        var calls = 0
        val startup = StartupPlaylistRefresh(settings, MutableStateFlow(false), { calls++; RefreshAllResult.Empty })
        val job = launch { startup.runOnce() }; runCurrent()
        settings.setRefreshOnOpen(false); job.join()
        assertEquals(0, calls)
        assertEquals(StartupRefreshState.Idle, startup.state.value)
    }
    @Test fun timeoutAndUnexpectedErrorsBecomeFixedFailure() = runTest {
        val settings = FakeSettingsRepository().apply { setRefreshOnOpen(true) }
        val slow = StartupPlaylistRefresh(settings, MutableStateFlow(true), { delay(1000); RefreshAllResult.Empty }, budgetMillis = 50)
        slow.runOnce()
        assertEquals(StartupRefreshState.Failed, slow.state.value)
        val broken = StartupPlaylistRefresh(settings, MutableStateFlow(true), { error("never show provider details") })
        broken.runOnce()
        assertEquals(StartupRefreshState.Failed, broken.state.value)
    }
    @Test fun callerCancellationPropagatesAndClearsProgress() = runTest {
        val settings = FakeSettingsRepository().apply { setRefreshOnOpen(true) }
        val startup = StartupPlaylistRefresh(settings, MutableStateFlow(true), { awaitCancellation() })
        val job = launch { startup.runOnce() }; runCurrent()
        assertEquals(StartupRefreshState.Refreshing, startup.state.value)
        job.cancelAndJoin()
        assertTrue(job.isCancelled)
        assertEquals(StartupRefreshState.Idle, startup.state.value)
    }
}
