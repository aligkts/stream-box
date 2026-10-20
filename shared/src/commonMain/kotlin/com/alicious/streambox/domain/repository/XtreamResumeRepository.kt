package com.alicious.streambox.domain.repository

/** One saved Xtream playback spot. */
data class XtreamResumeRow(
    val itemId: String,
    val title: String,
    val positionMillis: Long,
    val durationMillis: Long,
)

/** Local resume positions for Xtream movies and episodes; Xtream has no server-side resume. */
interface XtreamResumeRepository {
    /** Saves where [itemId] stopped. The stored duration is the larger of the saved and the given one. */
    suspend fun save(playlistId: String, itemId: String, title: String, positionMillis: Long, durationMillis: Long)

    /** Every saved spot of the playlist: itemId to (position, duration). */
    suspend fun positions(playlistId: String): Map<String, Pair<Long, Long>>

    /** Spots worth resuming (see `resumeFrom`), newest first. */
    suspend fun continueWatching(playlistId: String, limit: Int = 20): List<XtreamResumeRow>
}
