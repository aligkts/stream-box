package com.alicious.streambox.presentation.screens.channels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.alicious.streambox.analytics.Analytics
import com.alicious.streambox.analytics.AnalyticsEvents
import com.alicious.streambox.billing.BillingRepository
import com.alicious.streambox.billing.canUsePremium
import com.alicious.streambox.domain.model.Category
import com.alicious.streambox.domain.model.Channel
import com.alicious.streambox.domain.model.Playlist
import com.alicious.streambox.domain.repository.PlaylistRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
)

@OptIn(ExperimentalCoroutinesApi::class)
class ChannelsViewModel(
    private val playlistId: String,
    private val repository: PlaylistRepository,
    private val analytics: Analytics,
    private val billing: BillingRepository,
) : ViewModel() {

    private val query = MutableStateFlow("")
    private val selectedCategoryId = MutableStateFlow<String?>(null)
    private var searchTracked = false

    private val _paywallRequested = MutableStateFlow(false)
    val paywallRequested: StateFlow<Boolean> = _paywallRequested.asStateFlow()

    fun consumePaywallRequest() {
        _paywallRequested.value = false
    }

    private val allChannels = repository.observeChannels(
        playlistId = playlistId,
        categoryId = null,
        query = null,
    )

    val state: StateFlow<ChannelsUiState> = combine(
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
        val (q, cat) = queryAndCat
        val counts = mutableMapOf<String, Int>()
        for (channel in all) {
            val id = channel.categoryId ?: continue
            counts[id] = (counts[id] ?: 0) + 1
        }
        ChannelsUiState(
            playlist = playlist,
            categories = categories,
            selectedCategoryId = cat,
            channels = channels,
            query = q,
            totalCount = all.size,
            categoryCounts = counts,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = ChannelsUiState(),
    )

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
            if (next && !billing.canUsePremium()) {
                _paywallRequested.value = true
                return@launch
            }
            repository.setFavorite(channel.id, next)
            analytics.track(
                AnalyticsEvents.FAVORITE_TOGGLED,
                mapOf(AnalyticsEvents.PARAM_FAVORITE to next.toString()),
            )
        }
    }
}
