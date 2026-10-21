package com.alicious.streambox.presentation.screens.player

import kotlin.test.Test
import kotlin.test.assertEquals

class SubtitleOverlayTest {
    @Test fun liveCaptionKeepsNewestWordsAtNarrowWidths() {
        val phrase = "older words should leave room for the newest spoken words"
        assertEquals("newest spoken words", captionTailToFit(phrase) { it.length <= 20 })
        assertEquals("words", captionTailToFit(phrase) { it.length <= 5 })
        assertEquals("stword", captionTailToFit("unbrokenlatestword") { it.length <= 6 })
        assertEquals(phrase, captionTailToFit(phrase) { true })
    }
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
