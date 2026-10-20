package com.alicious.streambox.data.repository

import com.alicious.streambox.db.StreamBoxDatabase
import com.alicious.streambox.domain.repository.XtreamResumeRepository
import com.alicious.streambox.domain.repository.XtreamResumeRow
import com.alicious.streambox.player.resumeFrom
import com.alicious.streambox.util.nowEpochMs
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext

class SqlDelightXtreamResumeRepository(
    private val database: StreamBoxDatabase,
    private val now: () -> Long = ::nowEpochMs,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : XtreamResumeRepository {

    private val queries get() = database.xtreamResumeQueries

    override suspend fun save(
        playlistId: String,
        itemId: String,
        title: String,
        positionMillis: Long,
        durationMillis: Long,
    ) {
        withContext(io) {
            database.transaction {
                // A report still queued when the playlist was removed must not bring its rows back.
                database.playlistQueries.selectById(playlistId).executeAsOneOrNull() ?: return@transaction
                val stored = queries.selectOne(playlistId, itemId).executeAsOneOrNull()?.duration_ms ?: 0L
                // Strictly increasing so "newest first" holds even within one clock tick.
                val latest = queries.selectMaxUpdatedAt().executeAsOne().MAX ?: 0L
                queries.upsert(
                    playlist_id = playlistId,
                    item_id = itemId,
                    title = title,
                    position_ms = positionMillis.coerceAtLeast(0),
                    duration_ms = maxOf(stored, durationMillis.coerceAtLeast(0)),
                    updated_at = maxOf(now(), latest + 1),
                )
            }
        }
    }

    override suspend fun positions(playlistId: String): Map<String, Pair<Long, Long>> = withContext(io) {
        queries.selectByPlaylist(playlistId).executeAsList().associate { it.item_id to (it.position_ms to it.duration_ms) }
    }

    override suspend fun continueWatching(playlistId: String, limit: Int): List<XtreamResumeRow> = withContext(io) {
        queries.selectByPlaylist(playlistId).executeAsList()
            .asSequence()
            .filter { resumeFrom(it.position_ms, it.duration_ms) > 0 }
            .take(limit.coerceAtLeast(0))
            .map { XtreamResumeRow(it.item_id, it.title, it.position_ms, it.duration_ms) }
            .toList()
    }
}
