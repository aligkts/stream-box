package com.alicious.streambox.subtitles

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SubtitleLabelsTest {
    @Test
    fun languageCodesNormalise() {
        assertEquals("en", subtitleLanguageCode("eng"))
        assertEquals("en", subtitleLanguageCode("en-US"))
        assertEquals("en", subtitleLanguageCode("English"))
        assertEquals("tr", subtitleLanguageCode("Track 2 - [Turkish]"))
        assertEquals("tr", subtitleLanguageCode("tur"))
        assertEquals("xx", subtitleLanguageCode("XX"))
        assertNull(subtitleLanguageCode("und"))
        assertNull(subtitleLanguageCode(null))
    }

    @Test
    fun labelsPreferNameThenLanguageThenOrdinal() {
        assertEquals("Commentary", subtitleLabel("Commentary", "en", 1))
        assertEquals("English", subtitleLabel("Track 1 - [English]", null, 1))
        assertEquals("Turkish", subtitleLabel(null, "tr", 2))
        assertEquals("Track 3", subtitleLabel(" ", null, 3))
    }

    @Test
    fun duplicateLabelsGetCounters() =
        assertEquals(listOf("English", "English (2)", "Turkish"), uniqueLabels(listOf("English", "English", "Turkish")))
}
