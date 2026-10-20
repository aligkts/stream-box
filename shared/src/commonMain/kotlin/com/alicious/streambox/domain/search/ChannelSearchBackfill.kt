package com.alicious.streambox.domain.search

import com.alicious.streambox.db.StreamBoxDatabase
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield

/**
 * Fills `channel.search_name` for rows stored before it existed (schema v8). Works in batches inside transactions, walking a rowid cursor so each batch is a cheap range scan,
 * on [io], so an upgraded install with a large playlist never makes the UI wait. Safe to re-run: only
 * NULL rows are touched, so an interrupted run resumes where it stopped. Launched once at app start by `initKoin`.
 */
class ChannelSearchBackfill(
    private val database: StreamBoxDatabase,
    private val io: CoroutineDispatcher,
) {
    suspend fun run() = run(maxBatches = Int.MAX_VALUE)

    internal suspend fun run(maxBatches: Int) {
        var batches = 0
        var cursor = -1L
        while (batches < maxBatches) {
            val (filled, last) = withContext(io) {
                database.transactionWithResult {
                    val rows = database.channelQueries.selectMissingSearchName(cursor, BATCH_SIZE.toLong()).executeAsList()
                    rows.forEach { database.channelQueries.setSearchName(searchKey(it.name), it.id) }
                    rows.size to (rows.lastOrNull()?.row_id ?: cursor)
                }
            }
            cursor = last
            batches++
            if (filled < BATCH_SIZE) return
            yield()
        }
    }

    companion object {
        const val BATCH_SIZE = 500
    }
}
