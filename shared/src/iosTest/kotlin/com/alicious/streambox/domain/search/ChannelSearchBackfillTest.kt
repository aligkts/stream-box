package com.alicious.streambox.domain.search

import app.cash.sqldelight.driver.native.inMemoryDriver
import com.alicious.streambox.db.StreamBoxDatabase
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class ChannelSearchBackfillTest {
    private val testDispatcher = StandardTestDispatcher()
    private val database = StreamBoxDatabase(inMemoryDriver(StreamBoxDatabase.Schema))
    private val backfill = ChannelSearchBackfill(database, io = testDispatcher)

    /** Rows as an upgraded install has them: search_name is NULL. */
    private fun seedNullRows(count: Int) {
        database.transaction {
            repeat(count) { i ->
                database.channelQueries.insert(
                    id = "c$i", playlist_id = "p1", category_id = null, name = "Sky-Sports $i",
                    stream_url = "https://example.test/$i.m3u8", logo_url = null, is_favorite = 0, sort_order = 0,
                    search_name = null,
                )
            }
        }
    }

    private fun missing() = database.channelQueries.selectMissingSearchName(-1, 10_000).executeAsList().size

    @Test fun batchesAndResumes() = runTest(testDispatcher) {
        seedNullRows(1_200)

        // Interrupted after one batch: only that batch is filled.
        backfill.run(maxBatches = 1)
        assertEquals(1_200 - ChannelSearchBackfill.BATCH_SIZE, missing())

        // The next run fills the rest.
        backfill.run()
        assertEquals(0, missing())
        assertEquals("sky sports 7", database.channelQueries.selectById("c7").executeAsOne().search_name)
        assertEquals("sky sports 1199", database.channelQueries.selectById("c1199").executeAsOne().search_name)

        // A second run finds nothing left and changes nothing.
        database.channelQueries.setSearchName("marker", "c3")
        backfill.run()
        assertEquals(0, missing())
        assertEquals("marker", database.channelQueries.selectById("c3").executeAsOne().search_name)
    }

    @Test fun namesWithNoLettersAreNotRetriedForever() = runTest(testDispatcher) {
        database.channelQueries.insert(
            id = "x", playlist_id = "p1", category_id = null, name = "---", stream_url = "u",
            logo_url = null, is_favorite = 0, sort_order = 0, search_name = null,
        )

        backfill.run()

        assertEquals("", database.channelQueries.selectById("x").executeAsOne().search_name)
        assertEquals(0, missing())
    }
}
