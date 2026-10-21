package com.alicious.streambox.domain.playlist

import com.alicious.streambox.fakes.FakeSettingsRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class CopiedM3uUrlTest {
    @Test fun recognizesSinglePlaylistLinksAndPreservesCredentialsInQueryOnly() {
        for (url in listOf("https://media.test/list.m3u", "http://media.test/LIST.M3U8?token=example%2Bkey", "https://media.test/get.php?username=demo&password=example&type=m3u_plus")) {
            assertEquals(url, copiedM3uUrl("  $url\n"))
        }
    }
    @Test fun rejectsNonLinksAmbiguityAndUnboundedInput() {
        for (text in listOf(null, "", "https://media.test/video.mp4", "file:///list.m3u", "javascript:alert(1)",
            "https://user:example@media.test/list.m3u", "https://media.test/a.m3u https://media.test/b.m3u",
            "https://media.test/a\u0000.m3u", "https://media.test/" + "a".repeat(4096) + ".m3u", "https:///list.m3u")) {
            assertNull(copiedM3uUrl(text))
        }
    }
    @Test fun refreshPreferenceDefaultsOffAndCanBeChanged() = runTest {
        val settings = FakeSettingsRepository()
        assertFalse(settings.getRefreshOnOpen())
        assertFalse(settings.observeRefreshOnOpen().first())
        settings.setRefreshOnOpen(true)
        assertTrue(settings.getRefreshOnOpen())
        assertTrue(settings.observeRefreshOnOpen().first())
    }
}
