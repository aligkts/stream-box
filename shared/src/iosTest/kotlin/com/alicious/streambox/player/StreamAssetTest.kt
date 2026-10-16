package com.alicious.streambox.player

import kotlinx.cinterop.ExperimentalForeignApi
import platform.AVFoundation.AVURLAssetHTTPUserAgentKey
import platform.Foundation.NSURL
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@OptIn(ExperimentalForeignApi::class)
class StreamAssetTest {
    @Test
    fun validUserAgentUsesOnlyPublicAssetOptionOnIos16AndLater() {
        for (majorVersion in listOf(16L, 17L, 26L)) {
            val options = streamAssetOptions("StreamBox-Test/1.0", majorVersion)
            assertEquals(1, options?.size)
            assertEquals("StreamBox-Test/1.0", options?.get(AVURLAssetHTTPUserAgentKey))
        }
    }

    @Test
    fun absentOrBlankUserAgentLeavesSystemDefaultUntouched() {
        for (userAgent in listOf(null, "", " ", "\t", " \t ")) {
            assertNull(streamAssetOptions(userAgent, 16L))
        }
    }

    @Test
    fun headerInjectionIsRejectedRatherThanTrimmedOrForwarded() {
        for (userAgent in listOf(
            "StreamBox\rInjected: value", "StreamBox\nInjected: value",
            "StreamBox\r\nInjected: value", "\rStreamBox", "StreamBox\n",
        )) {
            assertNull(streamAssetOptions(userAgent, 16L))
        }
    }

    @Test
    fun validUserAgentIsPreservedVerbatim() {
        val value = " StreamBox/1.0 (iPhone; custom provider) "
        assertEquals(value, streamAssetOptions(value, 16L)?.get(AVURLAssetHTTPUserAgentKey))
    }

    @Test
    fun ios15OmitsUnsupportedOptionEvenForValidUserAgent() {
        assertNull(streamAssetOptions("StreamBox-Test/1.0", 15L))
    }

    @Test
    fun nativeAssetPreservesMediaUrlWithAndWithoutUserAgent() {
        // Asset construction is lazy: this test does not load or log the URL.
        val url = requireNotNull(NSURL.URLWithString("https://example.invalid/live/master.m3u8"))
        for (userAgent in listOf(null, "StreamBox-Test/1.0", "", "invalid\r\nvalue")) {
            assertEquals(url, createStreamAsset(url, userAgent).URL)
        }
    }

    @Test
    fun nativeAssetStillAcceptsLocalVideoWithoutUserAgent() {
        val url = NSURL.fileURLWithPath("/tmp/streambox-test-video.mp4")
        assertEquals(url, createStreamAsset(url, null).URL)
    }
}
