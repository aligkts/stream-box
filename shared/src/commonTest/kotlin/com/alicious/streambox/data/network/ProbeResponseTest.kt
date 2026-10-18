package com.alicious.streambox.data.network

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class ProbeResponseTest {
    @Test fun limitStatuses() {
        for (s in listOf(401, 403, 429, 509)) assertEquals(ProbeOutcome.ConnectionLimit, classifyProbeResponse(s, null, null, false))
    }

    @Test fun otherErrorsAreUnavailable() {
        assertEquals(ProbeOutcome.Unavailable, classifyProbeResponse(404, "text/html", "Not found", false))
        assertEquals(ProbeOutcome.Unavailable, classifyProbeResponse(503, null, null, true))
    }

    @Test fun limitTextInOkTextBody() {
        assertEquals(ProbeOutcome.ConnectionLimit, classifyProbeResponse(200, "text/plain", "Error: MAX CONNECTIONS reached", false))
    }

    @Test fun limitTextInErrorBody() {
        assertEquals(ProbeOutcome.ConnectionLimit, classifyProbeResponse(502, "text/html", "<b>connection limit</b>", false))
    }

    @Test fun binaryOkStreamIgnoresBody() {
        assertEquals(ProbeOutcome.Available, classifyProbeResponse(206, "video/mp2t", "max connections", false))
    }

    @Test fun manifestRules() {
        assertEquals(ProbeOutcome.Available, classifyProbeResponse(200, "application/vnd.apple.mpegurl", "﻿ #EXTM3U\n", true))
        assertEquals(ProbeOutcome.Unavailable, classifyProbeResponse(200, null, "<html>", true))
    }

    @Test fun defaultProbeDerivesFromCheck() = runTest {
        assertEquals(ProbeOutcome.NotCheckable, StreamProbe { _, _ -> null }.probe("rtmp://x", null))
    }
}
