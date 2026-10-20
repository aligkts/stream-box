package com.alicious.streambox.presentation.screens.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.alicious.streambox.analytics.Analytics
import com.alicious.streambox.analytics.AnalyticsEvents
import com.alicious.streambox.domain.model.LocalVideo
import com.alicious.streambox.domain.search.ChannelHit
import com.alicious.streambox.domain.search.SearchCatalog
import com.alicious.streambox.domain.search.searchKey
import com.alicious.streambox.player.PlaybackSession
import com.alicious.streambox.player.PlaybackState
import com.alicious.streambox.player.PlaybackSurface
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SearchUi(
    val query: String = "",
    val channels: List<ChannelHit> = emptyList(),
    val videos: List<LocalVideo> = emptyList(),
    val searching: Boolean = false,
) {
    override fun toString(): String = "SearchUi(query=<redacted>, channels=${channels.size}, videos=${videos.size}, searching=$searching)"

    /** Something is typed, but no word is long enough to search for. */
    val tooShort: Boolean get() = query.isNotBlank() && !isSearchable(query)
}

private fun isSearchable(query: String): Boolean =
    searchKey(query).split(' ').any { it.length >= SearchCatalog.MIN_TOKEN_LENGTH }

/**
 * Phone search across every playlist's channels and the user's own videos.
 * The query lives only in this state: it is never saved, logged or sent to analytics.
 */
class SearchViewModel(
    private val catalog: SearchCatalog,
    private val session: PlaybackSession,
    private val analytics: Analytics,
) : ViewModel() {

    private val _ui = MutableStateFlow(SearchUi())
    val ui: StateFlow<SearchUi> = _ui.asStateFlow()

    private var searchJob: Job? = null

    fun onQuery(q: String) {
        // A newer query always replaces the older one, whether it is still waiting or already searching.
        searchJob?.cancel()
        if (!isSearchable(q)) {
            _ui.value = SearchUi(query = q)
            return
        }
        _ui.update { it.copy(query = q, searching = true) }
        searchJob = viewModelScope.launch {
            delay(DEBOUNCE_MILLIS)
            val results = try {
                catalog.search(q, SearchCatalog.PHONE_LIMIT)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                ensureActive()
                _ui.update { it.copy(channels = emptyList(), videos = emptyList(), searching = false) }
                return@launch
            }
            ensureActive()
            _ui.update { it.copy(channels = results.channels, videos = results.videos, searching = false) }
            analytics.track(
                AnalyticsEvents.SEARCH_PERFORMED,
                mapOf(
                    AnalyticsEvents.PARAM_SURFACE to PlaybackSurface.PHONE.analyticsValue,
                    AnalyticsEvents.PARAM_RESULT_COUNT to AnalyticsEvents.countBucket(results.channels.size + results.videos.size),
                ),
            )
        }
    }

    /** The queue is the visible hits from the same playlist, in result order. */
    fun playChannel(hit: ChannelHit) {
        val queue = _ui.value.channels
            .filter { it.channel.playlistId == hit.channel.playlistId }
            .map { it.channel.id }
        session.play(hit.channel.id, queue, PlaybackSurface.PHONE)
    }

    /** Same rule as My videos: tapping the video that already plays keeps it going. */
    fun playVideo(v: LocalVideo) {
        if (session.external.value?.localVideoId == v.id && session.state.value !is PlaybackState.Error && !session.isLocalVideoFinished()) return
        session.playLocalVideo(v.id, PlaybackSurface.PHONE)
    }

    companion object {
        const val DEBOUNCE_MILLIS = 250L
    }
}
