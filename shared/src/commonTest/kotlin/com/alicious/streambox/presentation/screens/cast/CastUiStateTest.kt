package com.alicious.streambox.presentation.screens.cast

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CastUiStateTest {

    @Test
    fun noCarWinsOverAnyReceiverStatus() {
        assertEquals(CastPhase.NO_CAR, castUiState(false, "waiting", 3).phase)
    }

    @Test
    fun mapsReceiverStatuses() {
        assertEquals(CastPhase.STARTING, castUiState(true, "stopped", null).phase)
        assertEquals(CastPhase.READY, castUiState(true, "waiting", null).phase)
        assertEquals(CastPhase.QUOTA_EXCEEDED, castUiState(true, "quotaExceeded", 0).phase)
        assertEquals(CastPhase.FAILED, castUiState(true, "failed: no local network", null).phase)
    }

    @Test
    fun receivingCarriesTheTitleWhenThereIsOne() {
        val named = castUiState(true, "receiving:Match", 4)
        assertEquals(CastPhase.RECEIVING, named.phase)
        assertEquals("Match", named.title)
        assertEquals(4, named.freeCastsLeft)
        assertNull(castUiState(true, "receiving", null).title)
    }
}
