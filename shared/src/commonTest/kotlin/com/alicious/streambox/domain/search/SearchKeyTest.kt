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
    fun wildcardsBecomeSeparators() {
        assertEquals("", searchKey("%"))
        assertEquals("", searchKey("_"))
        assertEquals("a b", searchKey("a%_b"))
    }
}
