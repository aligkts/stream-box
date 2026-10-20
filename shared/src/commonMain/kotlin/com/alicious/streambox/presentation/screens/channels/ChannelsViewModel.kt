package com.alicious.streambox.presentation.screens.channels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.alicious.streambox.analytics.Analytics
import com.alicious.streambox.analytics.AnalyticsEvents
import com.alicious.streambox.domain.model.Category
import com.alicious.streambox.domain.model.Channel
import com.alicious.streambox.domain.model.Playlist
import com.alicious.streambox.domain.model.SourceType
import com.alicious.streambox.domain.playlist.XtreamHealthOptIn
import com.alicious.streambox.domain.repository.ChannelHealthRepository
import com.alicious.streambox.domain.repository.PlaylistRepository
import com.alicious.streambox.domain.repository.SettingsRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ChannelsUiState(
    val playlist: Playlist? = null,
    val categories: List<Category> = emptyList(),
    val selectedCategoryId: String? = null,
    val channels: List<Channel> = emptyList(),
    val query: String = "",
    val totalCount: Int = 0,
    val categoryCounts: Map<String, Int> = emptyMap(),
    /** Channels in the current selection that failed the background check and are hidden. */
    val hiddenCount: Int = 0,
    val showingHidden: Boolean = false,
    /** Non-null only for Xtream playlists while hiding is on: the per-playlist opt-in switch. */
    val xtreamHealth: XtreamHealthToggle? = null,
) {
    /** Xtream playlists also carry movies and series: the top bar offers "Movies & Series". */
    val showsMoviesAndSeries: Boolean get() = playlist?.sourceType == SourceType.XTREAM
}

data class XtreamHealthToggle(val enabled: Boolean)

internal fun xtreamHealthToggle(playlist: Playlist?, hideUnavailable: Boolean, enabled: Boolean): XtreamHealthToggle? =
    if (playlist?.sourceType == SourceType.XTREAM && hideUnavailable) XtreamHealthToggle(enabled) else null

/** What the hide filter needs: channels that failed the check, and whether to hide them now. */
internal data class HealthFilter(val unavailable: Set<String>, val hide: Boolean) {
    fun visible(channels: List<Channel>): List<Channel> =
        if (hide) channels.filter { it.id !in unavailable } else channels

    fun hiddenIn(channels: List<Channel>): Int = channels.count { it.id in unavailable }
}

private data class ChannelsRaw(
    val playlist: Playlist?,
    val categories: List<Category>,
    val all: List<Channel>,
    val channels: List<Channel>,
    val query: String,
    val categoryId: String?,
)

@OptIn(ExperimentalCoroutinesApi::class)
class ChannelsViewModel(
    private val playlistId: String,
    private val repository: PlaylistRepository,
    private val analytics: Analytics,
    health: ChannelHealthRepository,
    settings: SettingsRepository,
    private val xtreamHealth: XtreamHealthOptIn,
    private val requestHealthCheck: () -> Unit,
) : ViewModel() {

    private val showHidden = MutableStateFlow(false)

    private val xtreamEnabled = MutableStateFlow(false)

    private val query = MutableStateFlow("")
    private val selectedCategoryId = MutableStateFlow<String?>(null)
    private var searchTracked = false

    private val allChannels = repository.observeChannels(
        playlistId = playlistId,
        categoryId = null,
        query = null,
    )

    private val raw = combine(
        repository.observePlaylist(playlistId),
        repository.observeCategories(playlistId),
        allChannels,
        combine(query, selectedCategoryId) { q, cat -> q to cat }
            .flatMapLatest { (q, cat) ->
                repository.observeChannels(
                    playlistId = playlistId,
                    categoryId = cat,
                    query = q.ifBlank { null },
                )
            },
        combine(query, selectedCategoryId) { q, cat -> q to cat },
    ) { playlist, categories, all, channels, queryAndCat ->
        ChannelsRaw(playlist, categories, all, channels, queryAndCat.first, queryAndCat.second)
    }

    private val filter = combine(
        health.observeUnavailableIds(),
        settings.observeHideUnavailable(),
    ) { unavailable, hide -> unavailable to hide }

    val state: StateFlow<ChannelsUiState> = combine(raw, filter, showHidden, xtreamEnabled) { raw, (unavailable, hide), showing, xtreamOn ->
        val filter = HealthFilter(unavailable, hide = hide && !showing)
        val counts = mutableMapOf<String, Int>()
        for (channel in filter.visible(raw.all)) {
            val id = channel.categoryId ?: continue
            counts[id] = (counts[id] ?: 0) + 1
        }
        ChannelsUiState(
            playlist = raw.playlist,
            categories = raw.categories,
            selectedCategoryId = raw.categoryId,
            channels = filter.visible(raw.channels),
            query = raw.query,
            totalCount = filter.visible(raw.all).size,
            categoryCounts = counts,
            hiddenCount = if (hide) HealthFilter(unavailable, hide = true).hiddenIn(raw.channels) else 0,
            showingHidden = showing,
            xtreamHealth = xtreamHealthToggle(raw.playlist, hide, xtreamOn),
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = ChannelsUiState(),
    )

    init {
        viewModelScope.launch { xtreamEnabled.value = xtreamHealth.isEnabled(playlistId) }
        requestHealthCheck()
    }

    fun setXtreamHealth(enabled: Boolean) {
        xtreamEnabled.value = enabled
        viewModelScope.launch {
            xtreamHealth.setEnabled(playlistId, enabled)
            if (enabled) requestHealthCheck()
        }
    }

    fun toggleShowHidden() {
        showHidden.value = !showHidden.value
    }

    fun onQueryChange(value: String) {
        query.value = value
        if (!searchTracked && value.isNotBlank()) {
            searchTracked = true
            analytics.track(AnalyticsEvents.SEARCH_USED)
        }
    }

    fun onCategorySelected(categoryId: String?) {
        selectedCategoryId.value = categoryId
    }

    fun toggleFavorite(channel: Channel) {
        viewModelScope.launch {
            val next = !channel.isFavorite
            repository.setFavorite(channel.id, next)
            analytics.track(
                AnalyticsEvents.FAVORITE_TOGGLED,
                mapOf(AnalyticsEvents.PARAM_FAVORITE to next.toString()),
            )
        }
    }
}
