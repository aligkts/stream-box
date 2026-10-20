package com.alicious.streambox.domain.search

import kotlin.test.Test
import kotlin.test.assertEquals

class SearchKeyTest {
    @Test
    fun foldsCaseAccentsPunctuation() {
        assertEquals("sky sports hd", searchKey("SKY-Sports  HD"))
        assertEquals("tele cafe", searchKey("Télé Café"))
        assertEquals("nono", searchKey("Ñoño"))
        assertEquals("", searchKey("  "))
    }

    @Test
    fun combiningMarksDoNotSplitWords() {
        // lowercase() turns "İ" into "i" + U+0307 COMBINING DOT ABOVE.
        assertEquals("bein sports", searchKey("BEİN SPORTS"))
        // Decomposed (NFD) "Café": "e" + U+0301 COMBINING ACUTE ACCENT.
        assertEquals("cafe", searchKey("Cafe\u0301"))
        // Arabic harakat (non-spacing marks) stay inside the word.
        assertEquals("\u0645\u0631\u062D\u0628\u0627", searchKey("\u0645\u064E\u0631\u0652\u062D\u064E\u0628\u064B\u0627"))
    }

    @Test
    fun keepsNonLatinScripts() {
        assertEquals("первый канал", searchKey("Первый Канал"))
        assertEquals("αθηνα tv", searchKey("ΑΘΗΝΑ-TV"))
    }

    @Test
    fun wildcardsBecomeSeparators() {
        assertEquals("", searchKey("%"))
        assertEquals("", searchKey("_"))
        assertEquals("a b", searchKey("a%_b"))
    }
}
