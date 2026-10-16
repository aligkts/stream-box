package com.alicious.streambox.data.repository

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import com.alicious.streambox.db.StreamBoxDatabase
import com.alicious.streambox.domain.repository.ChannelHealthRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

class SqlDelightChannelHealthRepository(
    private val database: StreamBoxDatabase,
) : ChannelHealthRepository {

    private val io = Dispatchers.IO

    override fun observeUnavailableIds(): Flow<Set<String>> =
        database.channelHealthQueries
            .selectUnavailableIds()
            .asFlow()
            .mapToList(io)
            .map { it.toSet() }

    override suspend fun checkedSince(playlistId: String, sinceMillis: Long): Set<String> = withContext(io) {
        database.channelHealthQueries.selectCheckedSince(playlistId, sinceMillis).executeAsList().toSet()
    }

    override suspend fun record(results: Map<String, Boolean>, atMillis: Long) {
        if (results.isEmpty()) return
        withContext(io) {
            database.transaction {
                results.forEach { (id, available) ->
                    database.channelHealthQueries.upsert(id, if (available) 1L else 0L, atMillis)
                }
                database.channelHealthQueries.deleteOrphans()
            }
        }
    }
}
