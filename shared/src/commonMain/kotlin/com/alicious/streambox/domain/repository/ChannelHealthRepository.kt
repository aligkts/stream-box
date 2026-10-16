package com.alicious.streambox.domain.repository

import kotlinx.coroutines.flow.Flow

/** Whether channels answered the last background check. Channels never checked count as available. */
interface ChannelHealthRepository {
    fun observeUnavailableIds(): Flow<Set<String>>

    /** Ids in [playlistId] that were checked at or after [sinceMillis]. */
    suspend fun checkedSince(playlistId: String, sinceMillis: Long): Set<String>

    /** Stores one result per channel id, all stamped with [atMillis]. */
    suspend fun record(results: Map<String, Boolean>, atMillis: Long)
}
