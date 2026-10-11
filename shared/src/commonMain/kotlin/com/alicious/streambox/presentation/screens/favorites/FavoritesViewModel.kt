package com.alicious.streambox.presentation.screens.favorites

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.alicious.streambox.analytics.Analytics
import com.alicious.streambox.analytics.AnalyticsEvents
import com.alicious.streambox.domain.model.Channel
import com.alicious.streambox.domain.repository.PlaylistRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class FavoritesViewModel(
    private val repository: PlaylistRepository,
    private val analytics: Analytics,
) : ViewModel() {
    val favorites: StateFlow<List<Channel>> = repository
        .observeFavorites()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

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
