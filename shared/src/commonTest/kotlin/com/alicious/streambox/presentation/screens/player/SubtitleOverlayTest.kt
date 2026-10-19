package com.alicious.streambox.presentation.screens.player

import kotlin.test.Test
import kotlin.test.assertEquals

class SubtitleOverlayTest {
    @Test fun fontScalesWithHeightWithinBounds() {
        assertEquals(16f, subtitleFontSizeSp(200f))
        assertEquals(18f, subtitleFontSizeSp(400f))
        assertEquals(30f, subtitleFontSizeSp(1_000f))
    }

    @Test fun overlayRisesAboveControls() {
        assertEquals(112, subtitleBottomPaddingDp(true, true))
        assertEquals(64, subtitleBottomPaddingDp(true, false))
        assertEquals(24, subtitleBottomPaddingDp(false, true))
        assertEquals(24, subtitleBottomPaddingDp(false, false))
    }
}
