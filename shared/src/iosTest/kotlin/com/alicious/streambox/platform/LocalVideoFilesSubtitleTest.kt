package com.alicious.streambox.platform

import com.alicious.streambox.subtitles.MAX_SUBTITLE_BYTES
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LocalVideoFilesSubtitleTest {
    @Test fun writeThenReadRoundTripsUtf8() {
        val name = "test-roundtrip.srt"
        try {
            assertTrue(LocalVideoFiles.writeSubtitle(name, "1\nşğ ünç\n"))
            assertEquals("1\nşğ ünç\n", LocalVideoFiles.readSubtitle(name))
        } finally { LocalVideoFiles.delete(name) }
    }

    @Test fun readerRejectsFilesOver2MiB() {
        val name = "test-big.srt"
        try {
            assertTrue(LocalVideoFiles.writeSubtitle(name, "a".repeat(MAX_SUBTITLE_BYTES + 1)))
            assertNull(LocalVideoFiles.readSubtitle(name))
        } finally { LocalVideoFiles.delete(name) }
    }

    @Test fun readerAcceptsExactlyTheLimit() {
        val name = "test-limit.srt"
        try {
            assertTrue(LocalVideoFiles.writeSubtitle(name, "a".repeat(MAX_SUBTITLE_BYTES)))
            assertEquals(MAX_SUBTITLE_BYTES, LocalVideoFiles.readSubtitle(name)?.length)
        } finally { LocalVideoFiles.delete(name) }
    }

    @Test fun missingFileAndPathSeparatorsAreNull() {
        assertNull(LocalVideoFiles.readSubtitle("does-not-exist.srt"))
        assertNull(LocalVideoFiles.readSubtitle("../x.srt"))
        assertFalse(LocalVideoFiles.writeSubtitle("../x.srt", "a"))
    }
}
