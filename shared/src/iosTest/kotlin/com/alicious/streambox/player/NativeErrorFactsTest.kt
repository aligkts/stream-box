package com.alicious.streambox.player

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import platform.AVFoundation.AVFoundationErrorDomain
import platform.Foundation.NSError
import platform.Foundation.NSOSStatusErrorDomain
import platform.Foundation.NSURLErrorDomain
import platform.Foundation.NSURLErrorFailingURLStringErrorKey
import platform.Foundation.NSUnderlyingErrorKey
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull

@OptIn(ExperimentalCoroutinesApi::class)
class NativeErrorFactsTest {
    private fun error(domain: String?, code: Long, underlying: NSError? = null, extra: Map<Any?, Any?> = emptyMap()) =
        NSError.errorWithDomain(domain!!, code, extra + (underlying?.let { mapOf(NSUnderlyingErrorKey to it) } ?: emptyMap()))

    @Test fun chainIsFlattenedInOrder() {
        val facts = nativeErrorFacts(error(AVFoundationErrorDomain, -11800, error(NSOSStatusErrorDomain, -12847)), null)
        assertEquals(
            listOf(ErrorCode("AVFoundationErrorDomain", -11800), ErrorCode("NSOSStatusErrorDomain", -12847)),
            facts.codes,
        )
    }

    @Test fun urlNeverEntersFacts() {
        val facts = nativeErrorFacts(
            error(NSURLErrorDomain, -1004, extra = mapOf(NSURLErrorFailingURLStringErrorKey to "http://user:SECRET@host.test/x")),
            null,
        )
        val text = facts.toString()
        assertFalse("SECRET" in text)
        assertFalse("host.test" in text)
    }

    @Test fun httpStatusOutsideErrorRangeIgnored() {
        val failure = error(AVFoundationErrorDomain, -11800)
        assertNull(nativeErrorFacts(failure, 200).httpStatus)
        assertEquals(403, nativeErrorFacts(failure, 403).httpStatus)
    }

    @Test fun cyclicOrDeepChainIsBounded() {
        var chain: NSError? = null
        repeat(10) { chain = error(AVFoundationErrorDomain, -11800L - it, chain) }
        assertEquals(6, nativeErrorFacts(chain, null).codes.size)
    }

    @Test fun invalidUrlReportsMissing() = runTest {
        val player = IosStreamPlayer(backgroundScope)
        try {
            player.setMedia("   ", null)
            val state = assertIs<PlaybackState.Error>(player.state.value)
            assertEquals(PlaybackErrorKind.Missing, state.kind)
        } finally { player.release() }
    }
}
