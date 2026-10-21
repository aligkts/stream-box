package com.alicious.streambox.player

import kotlin.test.*

class LiveCaptionsTest {
    @Test fun unavailablePlatformAndMediaNeverStart() {
        var starts = 0
        val captions = LiveCaptionController(start = { _, _ -> starts++ }, stop = {})
        assertFalse(captions.start("en-US", eligible = false))
        assertEquals(LiveCaptionStatus.Unavailable, captions.state.value.status)
        assertEquals(0, starts)
    }
    @Test fun stopAndRestartRejectOldCallbacks() {
        val tokens = mutableListOf<String>()
        var stops = 0
        val captions = LiveCaptionController(start = { _, token -> tokens += token }, stop = { stops++ })
        assertTrue(captions.start("en-US", true))
        captions.report(tokens[0], LiveCaptionStatus.Running, "First")
        assertEquals("First", captions.state.value.text)
        captions.stop()
        captions.report(tokens[0], LiveCaptionStatus.Running, "Stale")
        assertNull(captions.state.value.text)
        assertTrue(captions.start("tr-TR", true))
        captions.report(tokens[0], LiveCaptionStatus.Running, "Wrong session")
        assertNull(captions.state.value.text)
        captions.report(tokens[1], LiveCaptionStatus.Running, "New")
        assertEquals("New", captions.state.value.text)
        assertEquals(1, stops)
    }
    @Test fun errorsClearTextAndInvalidateFurtherCallbacks() {
        var token = ""
        val captions = LiveCaptionController(start = { _, value -> token = value }, stop = {})
        captions.start("en-US", true)
        captions.report(token, LiveCaptionStatus.Running, "Words")
        captions.report(token, LiveCaptionStatus.ModelUnavailable, null)
        captions.report(token, LiveCaptionStatus.Running, "Too late")
        assertEquals(LiveCaptionStatus.ModelUnavailable, captions.state.value.status)
        assertNull(captions.state.value.text)
    }
    @Test fun textIsBoundedAndLocaleIsValidated() {
        var token = ""
        var starts = 0
        val captions = LiveCaptionController(start = { _, value -> token = value; starts++ }, stop = {})
        assertFalse(captions.start("unexpected", true))
        assertTrue(captions.start("en-US", true))
        captions.report(token, LiveCaptionStatus.Running, "a\n\nb\r\n" + "word ".repeat(1000))
        val text = captions.state.value.text!!
        assertTrue(text.length <= 160)
        assertFalse(text.contains('\n'))
        assertEquals(1, starts)
    }
}
