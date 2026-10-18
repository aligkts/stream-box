package com.alicious.streambox.platform

import kotlin.test.Test
import kotlin.test.assertEquals

class QrScanRelayTest {
    private val got = mutableListOf<String>()

    @Test fun cancel_leavesFieldUntouched() {
        val r = QrScanRelay(); r.begin { got += it }
        r.deliver(null); r.deliver("late")
        assertEquals(emptyList(), got)
    }

    @Test fun result_deliveredOnceTrimmed() {
        val r = QrScanRelay(); r.begin { got += it }
        r.deliver("  http://h/p.m3u?username=u&password=p \n"); r.deliver("  http://h/p.m3u?username=u&password=p \n")
        assertEquals(listOf("http://h/p.m3u?username=u&password=p"), got)
    }

    @Test fun blank_isIgnored() {
        val r = QrScanRelay(); r.begin { got += it }
        r.deliver("   ")
        assertEquals(emptyList(), got)
    }

    @Test fun newScanReplacesOldCallback() {
        val a = mutableListOf<String>(); val b = mutableListOf<String>()
        val r = QrScanRelay(); r.begin { a += it }; r.begin { b += it }
        r.deliver("x")
        assertEquals(emptyList(), a); assertEquals(listOf("x"), b)
    }
}
