package com.alicious.streambox.presentation.screens.cast

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.alicious.streambox.dlna.CastQuota
import com.alicious.streambox.player.PlaybackSession
import com.alicious.streambox.platform.CastReceiverControl
import com.alicious.streambox.platform.ScreenMirrorControl
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

enum class CastPhase { NO_CAR, STARTING, READY, RECEIVING, QUOTA_EXCEEDED, FAILED }

data class CastUiState(
    val phase: CastPhase = CastPhase.NO_CAR,
    /** What is being received, when the sender named it. */
    val title: String? = null,
    /** Null when casts are unlimited. */
    val freeCastsLeft: Int? = null,
)

/** Maps the receiver's raw status (see [CastReceiverControl.status]) to what the screen shows. */
internal fun castUiState(carConnected: Boolean, raw: String, freeCastsLeft: Int?): CastUiState {
    val phase = when {
        !carConnected -> CastPhase.NO_CAR
        raw == "waiting" -> CastPhase.READY
        raw.startsWith("receiving") -> CastPhase.RECEIVING
        raw == "quotaExceeded" -> CastPhase.QUOTA_EXCEEDED
        raw.startsWith("failed") -> CastPhase.FAILED
        else -> CastPhase.STARTING
    }
    val title = raw.removePrefix("receiving:").takeIf { phase == CastPhase.RECEIVING && raw.startsWith("receiving:") }
    return CastUiState(phase = phase, title = title?.ifBlank { null }, freeCastsLeft = freeCastsLeft)
}

/**
 * The phone Cast screen. Casts play on the car screen, so the receiver only runs while a car is
 * connected and this screen is shown (the car's own Cast tab can run it too).
 */
class CastViewModel(
    private val session: PlaybackSession,
    private val quota: CastQuota,
) : ViewModel() {

    val carConnected: StateFlow<Boolean> = session.carConnectedState

    val state: StateFlow<CastUiState> = combine(
        session.carConnectedState,
        CastReceiverControl.status,
        CastReceiverControl.status.map { quota.remainingFreeCasts() },
    ) { connected, raw, left -> castUiState(connected, raw, left) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CastUiState())

    val mirrorPhase: StateFlow<ScreenMirrorPhase> = combine(
        session.carConnectedState,
        ScreenMirrorControl.status,
    ) { connected, raw -> screenMirrorPhase(connected, raw) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ScreenMirrorPhase.UNAVAILABLE)

    val mirrorSupported: Boolean get() = ScreenMirrorControl.isSupported

    fun stopMirroring() {
        ScreenMirrorControl.stop?.invoke()
    }

    fun startReceiver() {
        CastReceiverControl.start?.invoke()
    }

    fun stopReceiver() {
        CastReceiverControl.stop?.invoke()
    }
}
