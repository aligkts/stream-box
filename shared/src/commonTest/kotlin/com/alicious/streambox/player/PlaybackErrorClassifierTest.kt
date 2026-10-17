package com.alicious.streambox.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlaybackErrorClassifierTest {
    private fun kindOf(domain: String, code: Long) =
        classifyNativeError(NativeErrorFacts(listOf(ErrorCode(domain, code))))

    private fun kindOfHttp(status: Int) =
        classifyNativeError(NativeErrorFacts(emptyList(), httpStatus = status))

    @Test fun tableRowsClassify() {
        val av = "AVFoundationErrorDomain"
        val url = "NSURLErrorDomain"
        val cm = "CoreMediaErrorDomain"
        listOf(401, 403).forEach { assertEquals(PlaybackErrorKind.Auth, kindOfHttp(it)) }
        listOf(-1012L, -1013L).forEach { assertEquals(PlaybackErrorKind.Auth, kindOf(url, it)) }
        assertEquals(PlaybackErrorKind.Auth, kindOf(cm, -12660))
        listOf(404, 410).forEach { assertEquals(PlaybackErrorKind.Missing, kindOfHttp(it)) }
        listOf(-1000L, -1100L).forEach { assertEquals(PlaybackErrorKind.Missing, kindOf(url, it)) }
        assertEquals(PlaybackErrorKind.Missing, kindOf(cm, -12938))
        listOf(-1001L, -1003L, -1004L, -1005L, -1009L, -1018L, -1020L)
            .forEach { assertEquals(PlaybackErrorKind.Network, kindOf(url, it)) }
        listOf(-11831L, -11835L, -11836L).forEach { assertEquals(PlaybackErrorKind.Protected, kindOf(av, it)) }
        listOf(-11821L, -11833L, -11839L, -11855L).forEach { assertEquals(PlaybackErrorKind.Codec, kindOf(av, it)) }
        listOf(-11822L, -11828L, -11829L, -11853L, -11864L).forEach { assertEquals(PlaybackErrorKind.Container, kindOf(av, it)) }
        assertEquals(PlaybackErrorKind.Transport, kindOf(av, -11850))
        assertEquals(PlaybackErrorKind.Transport, kindOf(url, -1002))
        assertEquals(
            PlaybackErrorKind.Auth,
            classifyNativeError(NativeErrorFacts(listOf(ErrorCode(cm, -12345)), httpStatus = 403)),
        )
    }

    @Test fun blockingCauseAnywhereInChainWins() {
        assertEquals(
            PlaybackErrorKind.Network,
            classifyNativeError(
                NativeErrorFacts(
                    listOf(ErrorCode("AVFoundationErrorDomain", -11828), ErrorCode("NSURLErrorDomain", -1009)),
                ),
            ),
        )
    }

    @Test fun blockingKindsFollowPrecedenceOrder() {
        val facts = NativeErrorFacts(
            listOf(
                ErrorCode("AVFoundationErrorDomain", -11831),
                ErrorCode("NSURLErrorDomain", -1009),
                ErrorCode("NSURLErrorDomain", -1100),
            ),
        )
        assertEquals(PlaybackErrorKind.Missing, classifyNativeError(facts))
    }

    @Test fun firstSwitchableMatchInChainOrderWins() {
        val facts = NativeErrorFacts(
            listOf(ErrorCode("AVFoundationErrorDomain", -11833), ErrorCode("AVFoundationErrorDomain", -11828)),
        )
        assertEquals(PlaybackErrorKind.Codec, classifyNativeError(facts))
    }

    @Test fun unknownAndEmptyAreNotSwitchable() {
        assertEquals(PlaybackErrorKind.Unknown, classifyNativeError(NativeErrorFacts(emptyList())))
        assertEquals(
            PlaybackErrorKind.Unknown,
            classifyNativeError(NativeErrorFacts(listOf(ErrorCode("AVFoundationErrorDomain", -11800)))),
        )
        assertFalse(PlaybackErrorKind.Unknown.engineSwitchable)
        assertFalse(PlaybackErrorKind.Auth.engineSwitchable)
        assertTrue(PlaybackErrorKind.Transport.engineSwitchable)
        assertTrue(PlaybackErrorKind.Codec.engineSwitchable)
        assertTrue(PlaybackErrorKind.Container.engineSwitchable)
    }

    @Test fun preflightSchemes() {
        assertEquals(PlaybackErrorKind.Missing, preflightErrorKind("  "))
        assertEquals(PlaybackErrorKind.Missing, preflightErrorKind("no-scheme/path"))
        assertEquals(PlaybackErrorKind.Transport, preflightErrorKind("rtsp://cam.test/live"))
        assertEquals(PlaybackErrorKind.Transport, preflightErrorKind("UDP://@239.0.0.1:1234"))
        assertNull(preflightErrorKind("https://media.test/a.m3u8"))
        assertNull(preflightErrorKind("HTTP://media.test/a.m3u8"))
        assertNull(preflightErrorKind("file:///v.mkv"))
    }

    @Test fun errorDefaultsToUnknownKind() {
        assertEquals(PlaybackErrorKind.Unknown, PlaybackState.Error("x").kind)
    }
}
