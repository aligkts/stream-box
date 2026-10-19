package com.alicious.streambox.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SubtitleSelectionTest {
    private val en = SubtitleTrack("a:0", "English", "en")
    private val sdh = SubtitleTrack("a:1", "English SDH", "en")
    private val tr = SubtitleTrack("a:2", "Turkish", "tr")

    @Test fun noIntentLeavesEngineDefault() = assertNull(reconcileSubtitle(null, listOf(en, tr), "a:0"))

    @Test fun offTurnsEmbeddedOff() {
        assertEquals(EmbeddedSelection(null), reconcileSubtitle(SubtitleIntent.Off, listOf(en), "a:0"))
        assertNull(reconcileSubtitle(SubtitleIntent.Off, listOf(en), null))
    }

    @Test fun externalTurnsEmbeddedOff() =
        assertEquals(EmbeddedSelection(null), reconcileSubtitle(SubtitleIntent.External, listOf(en), "a:0"))

    @Test fun embeddedMatchesLabelBeforeLanguage() =
        assertEquals(EmbeddedSelection("a:1"), reconcileSubtitle(SubtitleIntent.Embedded("English SDH", "en"), listOf(en, sdh), null))

    @Test fun embeddedLabelMatchIgnoresCase() =
        assertEquals(EmbeddedSelection("a:1"), reconcileSubtitle(SubtitleIntent.Embedded("english sdh", null), listOf(en, sdh), null))

    @Test fun embeddedFallsBackToLanguage() =
        assertEquals(EmbeddedSelection("a:2"), reconcileSubtitle(SubtitleIntent.Embedded("Türkçe", "tr"), listOf(en, tr), "a:0"))

    @Test fun embeddedWithoutMatchTurnsOff() =
        assertEquals(EmbeddedSelection(null), reconcileSubtitle(SubtitleIntent.Embedded("German", "de"), listOf(en, tr), "a:0"))

    @Test fun embeddedWithoutLanguageDoesNotMatchTracksWithoutLanguage() {
        val unknown = SubtitleTrack("a:3", "Track 4", null)
        assertEquals(EmbeddedSelection(null), reconcileSubtitle(SubtitleIntent.Embedded("Track 9", null), listOf(unknown), "a:3"))
    }

    @Test fun embeddedWaitsWhileTracksUnknown() =
        assertNull(reconcileSubtitle(SubtitleIntent.Embedded("Turkish", "tr"), emptyList(), null))

    @Test fun alreadyMatchingSelectionIsLeftAlone() =
        assertNull(reconcileSubtitle(SubtitleIntent.Embedded("Turkish", "tr"), listOf(en, tr), "a:2"))
}
