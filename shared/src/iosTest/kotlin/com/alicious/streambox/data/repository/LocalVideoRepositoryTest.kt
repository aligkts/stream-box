package com.alicious.streambox.data.repository

import app.cash.sqldelight.driver.native.inMemoryDriver
import com.alicious.streambox.db.StreamBoxDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LocalVideoRepositoryTest {
    private var clock = 100L
    private val repository = SqlDelightLocalVideoRepository(
        StreamBoxDatabase(inMemoryDriver(StreamBoxDatabase.Schema)),
        now = { clock++ },
    )

    @Test
    fun addsNewestFirstAndKeepsPosition() = runTest {
        val first = repository.add("First", "a.mov", 60_000, 10)
        val second = repository.add("Second", "b.mp4", 90_000, 20)
        repository.savePosition(first.id, 30_000)
        val all = repository.observeAll().first()
        assertEquals(listOf("Second", "First"), all.map { it.title })
        assertEquals(30_000, all.last().positionMillis)
        assertEquals(0, all.first().positionMillis)
        assertEquals("b.mp4", repository.get(second.id)?.fileName)
    }

    @Test
    fun deleteRemoves() = runTest {
        val video = repository.add("Clip", "c.mov", 1_000, 1)
        repository.delete(video.id)
        assertNull(repository.get(video.id))
    }

    @Test
    fun setSubtitleFile_roundTrips() = runTest {
        val video = repository.add("Clip", "c.mov", 1_000, 1)
        repository.setSubtitleFile(video.id, "s.srt")
        assertEquals("s.srt", repository.get(video.id)!!.subtitleFileName)
        repository.setSubtitleFile(video.id, null)
        assertNull(repository.get(video.id)!!.subtitleFileName)
    }
}
