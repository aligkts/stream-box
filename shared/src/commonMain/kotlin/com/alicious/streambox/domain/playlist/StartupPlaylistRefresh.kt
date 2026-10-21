package com.alicious.streambox.domain.playlist

import com.alicious.streambox.domain.repository.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

sealed interface StartupRefreshState {
    data object Idle : StartupRefreshState
    data object WaitingForPlayback : StartupRefreshState
    data object Refreshing : StartupRefreshState
    data class Updated(val count: Int) : StartupRefreshState
    data object Failed : StartupRefreshState
}

/** One opt-in attempt per process, not per activity, tab or foreground event. Never owns playback. */
class StartupPlaylistRefresh(
    private val settings: SettingsRepository,
    private val playbackIdle: Flow<Boolean>,
    private val refresh: suspend () -> RefreshAllResult,
    private val budgetMillis: Long = 30_000,
) {
    private val once = Mutex()
    private var attempted = false
    private val mutable = MutableStateFlow<StartupRefreshState>(StartupRefreshState.Idle)
    val state = mutable.asStateFlow()
    suspend fun runOnce() {
        val shouldRun = once.withLock { if (attempted) false else { attempted = true; true } }
        if (!shouldRun) return
        try {
            if (!settings.getRefreshOnOpen() || !settings.observeOnboardingCompleted().first()) return
            mutable.value = StartupRefreshState.WaitingForPlayback
            val enabled = combine(playbackIdle, settings.observeRefreshOnOpen()) { idle, on -> idle to on }
                .first { (idle, on) -> idle || !on }.second
            if (!enabled) { mutable.value = StartupRefreshState.Idle; return }
            mutable.value = StartupRefreshState.Refreshing
            mutable.value = when (val result = withTimeoutOrNull(budgetMillis) { refresh() }) {
                is RefreshAllResult.Success -> StartupRefreshState.Updated(result.updatedCount)
                RefreshAllResult.Empty, RefreshAllResult.Busy -> StartupRefreshState.Idle
                is RefreshAllResult.PartialFailure, null -> StartupRefreshState.Failed
            }
        } catch (e: CancellationException) {
            mutable.value = StartupRefreshState.Idle
            throw e
        } catch (_: Exception) { mutable.value = StartupRefreshState.Failed }
    }
    fun dismiss() {
        if (mutable.value is StartupRefreshState.Updated || mutable.value == StartupRefreshState.Failed) mutable.value = StartupRefreshState.Idle
    }
}
