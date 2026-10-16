package com.alicious.streambox.player

import com.alicious.streambox.fakes.FakeSettingsRepository
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class BackupStreamsTest {
    @Test fun savesNormalizedUrlsAndEmptyTextClearsThem() = runTest {
        val settings = FakeSettingsRepository()
        val backups = BackupStreams(settings)
        assertTrue(backups.save("a", " https://backup.test/a \nhttps://backup.test/a\nhttp://backup.test/b "))
        assertEquals(listOf("https://backup.test/a", "http://backup.test/b"), BackupStreams(settings).get("a"))
        assertTrue(backups.get("b").isEmpty())
        assertTrue(backups.save("a", ""))
        assertTrue(backups.get("a").isEmpty())
    }
    @Test fun invalidInputPreservesPreviousSavedList() = runTest {
        val backups = BackupStreams(FakeSettingsRepository())
        backups.save("a", "https://backup.test/good")
        listOf("file:///etc/passwd", "ftp://backup.test/live", "https://", "not a url", "https://backup.test/a b").forEach {
            assertFalse(backups.save("a", it))
            assertEquals(listOf("https://backup.test/good"), backups.get("a"))
        }
        assertFalse(backups.save("a", (1..6).joinToString("\n") { "https://backup.test/$it" }))
    }
}
