package com.alicious.streambox.domain.browser

import com.alicious.streambox.fakes.FakeSettingsRepository
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class BrowserFavoritesTest {
    @Test fun validatesUrlsWithoutLeakingOrDowngrading() {
        assertEquals("https://example.test/path?q=1", normalizeBrowserUrl("example.test/path?q=1"))
        assertEquals("http://127.0.0.1:8765/", normalizeBrowserUrl("http://127.0.0.1:8765/"))
        listOf("", "javascript:alert(1)", "file:///tmp/x", "blob:https://example.test/a", "https://user:secret@example.test/", "https://example.test/\nsecret", "https://", "//example.test", "https://example.test/" + "x".repeat(4096)).forEach {
            assertNull(normalizeBrowserUrl(it), "invalid input must be rejected")
        }
    }
    @Test fun favoritesSurviveRecreationAndDeduplicate() = runTest {
        val settings = FakeSettingsRepository()
        val favorites = BrowserFavorites(settings)
        assertTrue(favorites.save("example.test", "First"))
        assertTrue(favorites.save("https://example.test", "Updated"))
        val restored = BrowserFavorites(settings).all()
        assertEquals(1, restored.size)
        assertEquals("Updated", restored.single().title)
        assertEquals("https://example.test", restored.single().url)
        assertFalse(restored.single().toString().contains("example.test"))
        assertFalse(restored.single().toString().contains("Updated"))
        favorites.remove("https://example.test")
        assertTrue(favorites.all().isEmpty())
    }
    @Test fun corruptAndFutureStorageIsIgnored() = runTest {
        val settings = FakeSettingsRepository()
        for (value in listOf("broken", "{\"version\":2,\"items\":[]}", "x".repeat(262145))) {
            settings.setValue(BrowserFavorites.KEY, value)
            assertTrue(BrowserFavorites(settings).all().isEmpty())
        }
    }
    @Test fun boundedStorageAndInvalidEntries() = runTest {
        val f = BrowserFavorites(FakeSettingsRepository())
        assertFalse(f.save("file:///tmp/video", "Invalid"))
        for (i in 1..50) assertTrue(f.save("https://example.test/$i", "x".repeat(200)))
        assertFalse(f.save("https://example.test/overflow", "Overflow"))
        assertEquals(50, f.all().size)
        assertEquals(120, f.all().first().title.length)
        assertTrue(f.save("https://example.test/1", "Updated"))
    }
}
