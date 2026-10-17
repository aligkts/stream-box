package com.alicious.streambox.presentation.screens.about

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ThirdPartyNoticesTest {
    @Test
    fun parsesShippedNoticeFile() {
        val notice = parseNotice(SHIPPED_NOTICE, "LICENSE TEXT", "COMPONENTS")
        assertNotNull(notice)
        assertEquals("MobileVLCKit 3.7.3 (VideoLAN)", notice.title)
        assertEquals(2, notice.sources.size)
        assertEquals("https://code.videolan.org/videolan/VLCKit", notice.sources[0])
        assertTrue(notice.offer!!.contains("three years"))
        assertEquals("COMPONENTS", notice.componentsText)
    }

    @Test
    fun missingLicenseRejects() {
        assertNull(parseNotice(SHIPPED_NOTICE, "", null))
        assertNull(parseNotice(SHIPPED_NOTICE, "   ", null))
    }

    @Test
    fun missingTitleRejects() {
        val noTitle = SHIPPED_NOTICE.lines().filterNot { it.startsWith("Title:") }.joinToString("\n")
        assertNull(parseNotice(noTitle, "LICENSE TEXT", null))
    }

    @Test
    fun sourceButtonsAreLabelledByKindAndHost() {
        val notice = parseNotice(SHIPPED_NOTICE, "LICENSE TEXT", null)!!
        assertEquals(
            listOf("Source code (code.videolan.org)", "Source archive (download.videolan.org)"),
            notice.sources.map(::sourceLinkLabel),
        )
        assertEquals(2, notice.sources.map(::sourceLinkLabel).toSet().size)
    }

    @Test
    fun sourceRequestUsesSupportEmailAndNamesTheComponentAsTheTitleDoes() {
        val notice = parseNotice(SHIPPED_NOTICE, "LICENSE TEXT", null)!!
        assertEquals(
            "mailto:${com.alicious.streambox.config.AppConfig.SUPPORT_EMAIL}?subject=MobileVLCKit%203.7.3%20source%20request",
            sourceRequestUri(notice),
        )
    }

    private companion object {
        // Must match iosApp/ThirdParty/MobileVLCKit-NOTICE.txt (Task 7 diffs them).
        val SHIPPED_NOTICE = """Title: MobileVLCKit 3.7.3 (VideoLAN)
Summary: Compatibility playback uses MobileVLCKit and libVLC, licensed under the GNU Lesser General Public License version 2.1 or later. It is included unmodified as a separate dynamic library (Frameworks/MobileVLCKit.framework) that can be replaced with a compatible build.
Source: https://code.videolan.org/videolan/VLCKit
Source: https://download.videolan.org/pub/cocoapods/prod/MobileVLCKit-3.7.3-319ed2c0-79128878.tar.xz
Offer: For at least three years after you receive this version, email alicious.apps@gmail.com to receive the complete corresponding source code of MobileVLCKit for no more than the cost of distribution.

VLCKit revision: 319ed2c0
libVLC revision: 79128878
License: LGPL 2.1 or later. The full license text is in MobileVLCKit-COPYING.txt. Third-party libraries inside the framework are listed in MobileVLCKit-COMPONENTS.txt.
"""
    }
}
