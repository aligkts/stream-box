package com.alicious.streambox.domain.repository

import com.alicious.streambox.domain.model.LocalVideo
import kotlinx.coroutines.flow.Flow

interface LocalVideoRepository {
    /** Newest first. */
    fun observeAll(): Flow<List<LocalVideo>>
    suspend fun get(id: String): LocalVideo?
    suspend fun add(title: String, fileName: String, durationMillis: Long, sizeBytes: Long): LocalVideo
    suspend fun savePosition(id: String, positionMillis: Long)
    suspend fun setSubtitleFile(id: String, fileName: String?)
    suspend fun delete(id: String)
}
