package com.alicious.streambox.platform

import com.alicious.streambox.domain.model.LocalVideo
import com.alicious.streambox.fakes.FakeLocalVideoRepository
import com.alicious.streambox.subtitles.MAX_SUBTITLE_BYTES
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.coroutines.CoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LocalSubtitleAttacherTest {
    private val repo = FakeLocalVideoRepository(
        listOf(
            LocalVideo("v1", "Film", "v1.mov", 1, 0, 1, 0, subtitleFileName = "old.srt"),
            LocalVideo("v2", "Plain", "v2.mov", 1, 0, 1, 0),
        ),
    )
    private val writes = mutableListOf<Pair<String, String>>()
    private val deletes = mutableListOf<String>()
    private var writeOk = true

    private fun attacher() = LocalSubtitleAttacher(
        repository = repo,
        write = { name, text -> if (writeOk) writes += name to text; writeOk },
        delete = { deletes += it },
        newId = { "n1" },
    )

    private val srtHead = "1\n00:00:01,000 --> 00:00:02,000\n"

    @Test fun fileNameRule() {
        assertEquals("n1.srt", localSubtitleFileName("n1", "Movie.SRT"))
        assertEquals("n1.vtt", localSubtitleFileName("n1", "a.vtt"))
        assertEquals("a_b.srt", localSubtitleFileName("a/b", "a.srt"))
        assertNull(localSubtitleFileName("n1", "a.ass"))
        assertNull(localSubtitleFileName("n1", null))
    }

    @Test fun attach_validCp1254Srt_writesUtf8AndStoresName() = runTest {
        val bytes = srtHead.encodeToByteArray() + byteArrayOf(0xFE.toByte())
        assertEquals(SubtitleImportResult.ADDED, attacher().attach("v2", "x.srt", bytes))
        assertEquals(1, writes.size)
        assertEquals("n1.srt", writes.single().first)
        assertTrue(writes.single().second.contains("ş"))
        assertEquals("n1.srt", repo.get("v2")!!.subtitleFileName)
    }

    @Test fun attach_replacesOldFileAndDeletesIt() = runTest {
        assertEquals(SubtitleImportResult.ADDED, attacher().attach("v1", "x.srt", (srtHead + "Hi\n").encodeToByteArray()))
        assertEquals("n1.srt", repo.get("v1")!!.subtitleFileName)
        assertEquals(listOf("old.srt"), deletes)
    }

    @Test fun attach_rejectsUnsupportedExtension() = runTest {
        assertEquals(SubtitleImportResult.UNSUPPORTED, attacher().attach("v1", "x.ass", (srtHead + "Hi\n").encodeToByteArray()))
        assertTrue(writes.isEmpty())
    }

    @Test fun attach_rejectsOver2MiB() = runTest {
        assertEquals(SubtitleImportResult.TOO_LARGE, attacher().attach("v1", "x.srt", ByteArray(MAX_SUBTITLE_BYTES + 1)))
        assertTrue(writes.isEmpty())
    }

    @Test fun attach_rejectsFileWithoutCues() = runTest {
        assertEquals(SubtitleImportResult.EMPTY, attacher().attach("v1", "a.srt", "%PDF-1.4".encodeToByteArray()))
        assertTrue(writes.isEmpty())
    }

    @Test fun attach_writeFailure_keepsOldSubtitle() = runTest {
        writeOk = false
        assertEquals(SubtitleImportResult.FAILED, attacher().attach("v1", "x.srt", (srtHead + "Hi\n").encodeToByteArray()))
        assertEquals("old.srt", repo.get("v1")!!.subtitleFileName)
        assertTrue(deletes.isEmpty())
    }

    @Test fun attach_unknownVideo_fails() = runTest {
        assertEquals(SubtitleImportResult.FAILED, attacher().attach("nope", "x.srt", (srtHead + "Hi\n").encodeToByteArray()))
        assertTrue(writes.isEmpty())
    }

    @Test fun attach_videoDeletedDuringWrite_deletesNewFileAndFails() = runTest {
        val attacher = LocalSubtitleAttacher(
            repository = repo,
            write = { name, text ->
                writes += name to text
                repo.videos.value = repo.videos.value.filterNot { it.id == "v2" }
                true
            },
            delete = { deletes += it },
            newId = { "n1" },
        )
        assertEquals(SubtitleImportResult.FAILED, attacher.attach("v2", "x.srt", (srtHead + "Hi\n").encodeToByteArray()))
        assertEquals(listOf("n1.srt"), deletes)
    }

    @Test fun attach_cp1254UnderLimitButUtf8OverLimit_isTooLarge() = runTest {
        val head = (srtHead + "Hi").encodeToByteArray()
        // 0xFE alone is not valid UTF-8, so the file decodes as cp1254 and every 0xFE becomes "ş" (2 bytes in UTF-8).
        val bytes = head + ByteArray(MAX_SUBTITLE_BYTES - head.size) { 0xFE.toByte() }
        assertEquals(MAX_SUBTITLE_BYTES, bytes.size)
        assertEquals(SubtitleImportResult.TOO_LARGE, attacher().attach("v2", "x.srt", bytes))
        assertTrue(writes.isEmpty())
        assertNull(repo.get("v2")!!.subtitleFileName)
    }

    @Test fun remove_clearsColumnAndDeletesFile() = runTest {
        attacher().remove("v1")
        assertNull(repo.get("v1")!!.subtitleFileName)
        assertEquals(listOf("old.srt"), deletes)
    }

    /** Counts the work handed to it, so a test can prove the attacher left the caller's thread. */
    private class CountingDispatcher(private val delegate: CoroutineDispatcher) : CoroutineDispatcher() {
        var dispatches = 0
        override fun dispatch(context: CoroutineContext, block: Runnable) {
            dispatches++
            delegate.dispatch(context, block)
        }
    }

    @Test fun attachAndRemove_runOnTheIoDispatcher() = runTest {
        val io = CountingDispatcher(StandardTestDispatcher(testScheduler))
        val attacher = LocalSubtitleAttacher(repo, write = { _, _ -> true }, delete = { deletes += it }, newId = { "n1" }, ioDispatcher = io)
        assertEquals(SubtitleImportResult.ADDED, attacher.attach("v2", "x.srt", (srtHead + "Hi\n").encodeToByteArray()))
        assertTrue(io.dispatches > 0)
        val afterAttach = io.dispatches
        attacher.remove("v2")
        assertTrue(io.dispatches > afterAttach)
        assertNull(repo.get("v2")!!.subtitleFileName)
    }
}
