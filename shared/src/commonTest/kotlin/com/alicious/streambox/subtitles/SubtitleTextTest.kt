package com.alicious.streambox.subtitles

import kotlin.test.Test
import kotlin.test.assertEquals

class SubtitleTextTest {
    @Test
    fun utf8WithBomDecodes() = assertEquals(
        "Merhaba ş",
        decodeSubtitleBytes(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "Merhaba ş".encodeToByteArray()),
    )

    @Test
    fun utf8WithoutBomDecodes() = assertEquals("Merhaba ş", decodeSubtitleBytes("Merhaba ş".encodeToByteArray()))

    @Test
    fun utf16LeBomDecodes() = assertEquals(
        "Aş",
        decodeSubtitleBytes(byteArrayOf(0xFF.toByte(), 0xFE.toByte(), 0x41, 0x00, 0x5F, 0x01)),
    )

    @Test
    fun utf16BeBomDecodes() = assertEquals(
        "Aş",
        decodeSubtitleBytes(byteArrayOf(0xFE.toByte(), 0xFF.toByte(), 0x00, 0x41, 0x01, 0x5F)),
    )

    @Test
    fun invalidUtf8FallsBackToWindows1254() = assertEquals(
        "ığşİĞŞ€é",
        decodeSubtitleBytes(
            intArrayOf(0xFD, 0xF0, 0xFE, 0xDD, 0xD0, 0xDE, 0x80, 0xE9).map { it.toByte() }.toByteArray(),
        ),
    )

    @Test
    fun asciiIsUnchanged() = assertEquals("Hello, 1 --> 2", decodeSubtitleBytes("Hello, 1 --> 2".encodeToByteArray()))
}
