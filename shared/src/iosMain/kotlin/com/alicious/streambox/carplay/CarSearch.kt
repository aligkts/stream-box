package com.alicious.streambox.carplay

import com.alicious.streambox.analytics.Analytics
import com.alicious.streambox.analytics.AnalyticsEvents
import com.alicious.streambox.domain.model.Channel
import com.alicious.streambox.domain.model.LocalVideo
import com.alicious.streambox.domain.search.SearchCatalog
import com.alicious.streambox.domain.search.SearchResults
import com.alicious.streambox.domain.search.searchKey
import com.alicious.streambox.player.PlaybackSurface
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/** The car window's letter grid, row by row: A–Z, 0–9, then Space, backspace and Clear. English only. */
object CarSearchKeys {
    const val SPACE = "␣"
    const val BACKSPACE = "⌫"
    const val CLEAR = "Clear"

    val rows: List<List<String>> = listOf(
        ('A'..'M').map { it.toString() },
        ('N'..'Z').map { it.toString() },
        ('0'..'9').map { it.toString() },
        listOf(SPACE, BACKSPACE, CLEAR),
    )
}

/** The longest query the car grid builds. */
const val CAR_QUERY_MAX_LENGTH = 40

/**
 * The query after pressing [key] on the car grid. Letters and digits are appended as shown (upper case);
 * a space is never leading or doubled; the query stops growing at [CAR_QUERY_MAX_LENGTH]. Unknown keys change nothing.
 */
fun applyKey(query: String, key: String): String = when (key) {
    CarSearchKeys.CLEAR -> ""
    CarSearchKeys.BACKSPACE -> query.dropLast(1)
    CarSearchKeys.SPACE ->
        if (query.isEmpty() || query.endsWith(' ') || query.length >= CAR_QUERY_MAX_LENGTH) query else "$query "
    else ->
        if (key.length == 1 && key[0].let { it in 'A'..'Z' || it in '0'..'9' } && query.length < CAR_QUERY_MAX_LENGTH) {
            query + key
        } else {
            query
        }
}

/** Recheck the current park gate when a tap arrives, including queued taps after a gate change. */
fun applyParkedKey(query: String, key: String, videoAllowed: Boolean): String =
    if (videoAllowed) applyKey(query, key) else query

/**
 * Callback-based search for the car window: channel names across playlists and the user's own video titles,
 * at most [SearchCatalog.CAR_LIMIT] channels, after a [DEBOUNCE_MILLIS] pause. Callbacks run on [scope]'s
 * dispatcher (main in production). A newer search replaces one that has not answered yet.
 * The query is never logged; analytics gets only the surface and a result-count bucket.
 */
class CarSearch(
    private val catalog: SearchCatalog,
    private val scope: CoroutineScope,
    private val analytics: Analytics? = null,
) {
    /** The last search; touched only on [scope]'s dispatcher. */
    private var job: Job? = null

    fun search(query: String, onResult: (List<Channel>, List<LocalVideo>) -> Unit): Cancellable {
        job?.cancel()
        val searchable = searchKey(query).split(' ').any { it.length >= SearchCatalog.MIN_TOKEN_LENGTH }
        val launched = scope.launch {
            if (!searchable) {
                onResult(emptyList(), emptyList())
                return@launch
            }
            delay(DEBOUNCE_MILLIS)
            val results = try {
                catalog.search(query, SearchCatalog.CAR_LIMIT)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                SearchResults.EMPTY // Quiet: a failed lookup shows no results rather than crashing the car window.
            }
            ensureActive()
            onResult(results.channels.map { it.channel }, results.videos)
            analytics?.track(
                AnalyticsEvents.SEARCH_PERFORMED,
                mapOf(
                    AnalyticsEvents.PARAM_SURFACE to PlaybackSurface.CAR.analyticsValue,
                    AnalyticsEvents.PARAM_RESULT_COUNT to
                        AnalyticsEvents.countBucket(results.channels.size + results.videos.size),
                ),
            )
        }
        job = launched
        return Cancellable { launched.cancel() }
    }

    companion object {
        const val DEBOUNCE_MILLIS = 250L
    }
}
