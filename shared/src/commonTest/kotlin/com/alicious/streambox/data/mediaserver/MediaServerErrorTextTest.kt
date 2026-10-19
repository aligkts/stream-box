package com.alicious.streambox.data.mediaserver

import io.ktor.client.plugins.HttpRequestTimeoutException
import kotlinx.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals

class MediaServerErrorTextTest {
    @Test fun unauthorizedDuringSignInIsWrongCredentials() {
        assertEquals(MediaServerError.WRONG_CREDENTIALS, mediaServerErrorText(MediaServerHttpException(401), duringSignIn = true))
    }

    @Test fun unauthorizedWhileBrowsingAsksToSignInAgain() {
        assertEquals(MediaServerError.SIGN_IN_AGAIN, mediaServerErrorText(MediaServerHttpException(401)))
    }

    @Test fun notAServer() {
        assertEquals(MediaServerError.NOT_A_SERVER, mediaServerErrorText(NotAMediaServerException()))
        assertEquals(MediaServerError.NOT_A_SERVER, mediaServerErrorText(NotAMediaServerException(), duringSignIn = true))
    }

    @Test fun ioAndTimeoutAreUnreachable() {
        assertEquals(MediaServerError.UNREACHABLE, mediaServerErrorText(IOException("connect http://host:8096?ApiKey=tok")))
        assertEquals(MediaServerError.UNREACHABLE, mediaServerErrorText(HttpRequestTimeoutException("http://host", 1_000)))
    }

    @Test fun otherFailuresAreGeneric() {
        assertEquals(MediaServerError.FAILED, mediaServerErrorText(MediaServerHttpException(500)))
        assertEquals(MediaServerError.FAILED, mediaServerErrorText(IllegalStateException("token tok")))
    }

    @Test fun mappedValuesCarryNoMessage() {
        // The result is a closed enum: nothing from the exception (which may hold a URL or token) leaks through.
        val secret = "http://host:8096/Videos/x/stream?ApiKey=tok"
        val inputs = listOf(
            IOException(secret),
            IllegalStateException(secret),
            HttpRequestTimeoutException(secret, 1_000),
        )
        for (e in inputs) {
            for (signIn in listOf(false, true)) {
                val text = mediaServerErrorText(e, signIn).toString()
                kotlin.test.assertFalse(text.contains("tok") || text.contains("host"), text)
            }
        }
    }
}
