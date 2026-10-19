package com.alicious.streambox.player

import kotlin.test.*

class NativeSubtitlesTest {
    @Test fun forcedOnlyOptionsAreDroppedAndIdsKeepTheGroupIndex() {
        val tracks = nativeSubtitleTracks(listOf(
            NativeLegibleOption(0, "English", "en", forcedOnly = false),
            NativeLegibleOption(1, "English Forced", "en", forcedOnly = true),
            NativeLegibleOption(2, "Türkçe", "tr-TR", forcedOnly = false),
        ))
        assertEquals(listOf(SubtitleTrack("av:0", "English", "en"), SubtitleTrack("av:2", "Türkçe", "tr")), tracks)
    }
    @Test fun blankNamesFallBackToLanguageThenOrdinalAndDuplicatesAreNumbered() {
        val tracks = nativeSubtitleTracks(listOf(
            NativeLegibleOption(0, "", "tur", forcedOnly = false),
            NativeLegibleOption(1, null, null, forcedOnly = false),
            NativeLegibleOption(2, "Turkish", "tr", forcedOnly = false),
        ))
        assertEquals(listOf("Turkish", "Track 2", "Turkish (2)"), tracks.map { it.label })
        assertEquals(listOf("tr", null, "tr"), tracks.map { it.language })
    }
    @Test fun textStyleRuleRaisesRelativeFontSizeTo125() {
        val rules = subtitleTextStyleRules()
        assertEquals(1, rules.size)
        assertEquals(125, (rules.single().textMarkupAttributes.values.single() as Number).toInt())
    }
}
