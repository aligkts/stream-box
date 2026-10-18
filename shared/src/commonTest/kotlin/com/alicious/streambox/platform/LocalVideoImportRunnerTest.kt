package com.alicious.streambox.platform

import com.alicious.streambox.fakes.FakeLocalVideoRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class LocalVideoImportRunnerTest {
    private val repo = FakeLocalVideoRepository()
    private val statuses = mutableListOf<ImportStatus>()
    private fun v(t: String) = ImportedVideo(t, "$t.mp4", 1, 1)
    private val titles get() = repo.videos.value.map { it.title }

    private fun TestScope.io() = StandardTestDispatcher(testScheduler, "io")
    private fun TestScope.runner(io: CoroutineDispatcher) = LocalVideoImportRunner(
        repo, CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler)), io, statuses::add,
    )

    @Test fun titleAndFileNameRules() {
        assertEquals("Holiday", localVideoTitle("Holiday.MP4"))
        assertEquals("a.b", localVideoTitle("a.b.mov"))
        assertEquals("My clip", localVideoTitle("My clip"))
        assertEquals("Video", localVideoTitle(null)); assertEquals("Video", localVideoTitle(".mp4")); assertEquals("Video", localVideoTitle("  "))
        assertEquals("u1.mov", localVideoFileName("u1", "VID.MOV", null))
        assertEquals("u1.webm", localVideoFileName("u1", "clip", "webm"))
        assertEquals("u1.mp4", localVideoFileName("u1", "x.mp4/evil", "../x"))
        assertFalse(localVideoFileName("u1", "a/b.c/d", null).contains('/'))
    }

    @Test fun pickedTitleFallsBackToDateForBareNumbers() {
        val date = "2026-10-18 09:05"
        // The Photo Picker reports the media id ("20") as the display name.
        assertEquals("Video 2026-10-18 09:05", pickedVideoTitle("20", date))
        assertEquals("Video 2026-10-18 09:05", pickedVideoTitle("20.mp4", date))
        assertEquals("Video 2026-10-18 09:05", pickedVideoTitle(null, date))
        assertEquals("Video 2026-10-18 09:05", pickedVideoTitle("  ", date))
        assertEquals("Video 2026-10-18 09:05", pickedVideoTitle(".mp4", date))
        assertEquals("Holiday", pickedVideoTitle("Holiday.MP4", date))
        assertEquals("VID_20261018", pickedVideoTitle("VID_20261018.mp4", date))
        assertEquals("20 seconds", pickedVideoTitle("20 seconds.mov", date))
        assertTrue(isPlaceholderVideoName("0042.mkv")); assertFalse(isPlaceholderVideoName("clip1"))
    }

    @Test fun emptySelection_reportsIdleAndAddsNothing() = runTest {
        runner(io()).import(emptyList<String>()) { v(it) }
        runCurrent()
        assertEquals(listOf(ImportStatus.IDLE), statuses)
        assertEquals(emptyList(), titles)
    }

    @Test fun twoVideos_registeredInPickOrder_thenIdle() = runTest {
        runner(io()).import(listOf("A", "B")) { v(it) }
        runCurrent()
        assertEquals(listOf("A", "B"), titles)
        assertEquals(listOf(ImportStatus.IMPORTING, ImportStatus.IDLE), statuses)
    }

    @Test fun oneFailingItem_registersOthersAndReportsFailed() = runTest {
        runner(io()).import(listOf("A", "B", "C")) { if (it == "B") throw Exception("disk") else v(it) }
        runCurrent()
        assertEquals(listOf("A", "C"), titles)
        assertEquals(ImportStatus.FAILED, statuses.last())
        assertEquals(1, statuses.count { it == ImportStatus.IMPORTING })
    }

    @Test fun copyRunsOnIoDispatcher() = runTest {
        val io = io()
        var seen: CoroutineDispatcher? = null
        runner(io).import(listOf("A")) { seen = currentCoroutineContext()[CoroutineDispatcher]; v(it) }
        runCurrent()
        assertSame(io, seen)
    }

    @Test fun emptySelectionWhileImporting_staysImporting() = runTest {
        val gate = CompletableDeferred<Unit>()
        val r = runner(io())
        r.import(listOf("A")) { gate.await(); v(it) }
        runCurrent()
        r.import(emptyList<String>()) { v(it) }
        runCurrent()
        assertEquals(listOf(ImportStatus.IMPORTING), statuses)
        gate.complete(Unit); runCurrent()
        assertEquals(ImportStatus.IDLE, statuses.last())
    }

    @Test fun secondImportWhileFirstRuns_keepsImportingUntilBothFinish() = runTest {
        val gate = CompletableDeferred<Unit>()
        val r = runner(io())
        r.import(listOf("A")) { gate.await(); v(it) }
        runCurrent()
        r.import(listOf("X")) { v(it) }
        runCurrent()
        assertEquals(listOf(ImportStatus.IMPORTING, ImportStatus.IMPORTING), statuses)
        gate.complete(Unit); runCurrent()
        assertEquals(listOf("A", "X"), titles)
        assertEquals(listOf(ImportStatus.IMPORTING, ImportStatus.IMPORTING, ImportStatus.IDLE), statuses)
    }

    @Test fun failureInFirstBatch_reportedAfterOverlappingSecondSucceeds() = runTest {
        val gate = CompletableDeferred<Unit>()
        val r = runner(io())
        r.import(listOf("A")) { gate.await(); throw Exception("x") }
        runCurrent()
        r.import(listOf("X")) { v(it) }
        runCurrent()
        gate.complete(Unit); runCurrent()
        assertEquals(ImportStatus.FAILED, statuses.last())
        assertEquals(listOf("X"), titles)
    }
}
