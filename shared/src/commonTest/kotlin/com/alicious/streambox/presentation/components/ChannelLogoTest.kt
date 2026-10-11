package com.alicious.streambox.presentation.components

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ChannelLogoTest {

    @Test
    fun initial_isFirstLetterUppercased() {
        assertEquals("S", channelInitial("show tv"))
        assertEquals("T", channelInitial("  trt 1"))
    }

    @Test
    fun initial_forBlankName_isDot() {
        assertEquals("·", channelInitial("   "))
        assertEquals("·", channelInitial(""))
    }

    @Test
    fun logoUrl_acceptsOnlyHttpAndHttps() {
        assertEquals("https://a.test/x.png", usableLogoUrl("  https://a.test/x.png "))
        assertEquals("HTTP://a.test/x.png", usableLogoUrl("HTTP://a.test/x.png"))
        assertNull(usableLogoUrl("file:///x.png"))
        assertNull(usableLogoUrl(""))
        assertNull(usableLogoUrl(null))
    }

    @Test
    fun initialIsShown_untilTheImageHasLoaded() {
        assertTrue(showsInitial(hasUrl = false, imageLoaded = false))
        assertTrue(showsInitial(hasUrl = true, imageLoaded = false))
        assertFalse(showsInitial(hasUrl = true, imageLoaded = true))
    }
}
