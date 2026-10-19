package com.alicious.streambox.data.repository

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import com.alicious.streambox.db.Local_video
import com.alicious.streambox.db.StreamBoxDatabase
import com.alicious.streambox.domain.model.LocalVideo
import com.alicious.streambox.domain.repository.LocalVideoRepository
import com.alicious.streambox.util.nowEpochMs
import com.alicious.streambox.util.randomId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

class SqlDelightLocalVideoRepository(
    private val database: StreamBoxDatabase,
    private val now: () -> Long = ::nowEpochMs,
) : LocalVideoRepository {

    private val io = Dispatchers.IO
    private val queries get() = database.localVideoQueries

    override fun observeAll(): Flow<List<LocalVideo>> =
        queries.selectAll().asFlow().mapToList(io).map { rows -> rows.map { it.toDomain() } }

    override suspend fun get(id: String): LocalVideo? = withContext(io) {
        queries.selectById(id).executeAsOneOrNull()?.toDomain()
    }

    override suspend fun add(title: String, fileName: String, durationMillis: Long, sizeBytes: Long): LocalVideo =
        withContext(io) {
            val id = randomId()
            queries.insert(id, title, fileName, durationMillis, sizeBytes, now())
            queries.selectById(id).executeAsOne().toDomain()
        }

    override suspend fun savePosition(id: String, positionMillis: Long) {
        withContext(io) { queries.updatePosition(positionMillis.coerceAtLeast(0), id) }
    }

    override suspend fun setSubtitleFile(id: String, fileName: String?) {
        withContext(io) { queries.updateSubtitle(fileName, id) }
    }

    override suspend fun delete(id: String) {
        withContext(io) { queries.deleteById(id) }
    }

    private fun Local_video.toDomain() = LocalVideo(
        id = id,
        title = title,
        fileName = file_name,
        durationMillis = duration_ms,
        positionMillis = position_ms,
        sizeBytes = size_bytes,
        addedAt = added_at,
        subtitleFileName = subtitle_file_name,
    )
}
