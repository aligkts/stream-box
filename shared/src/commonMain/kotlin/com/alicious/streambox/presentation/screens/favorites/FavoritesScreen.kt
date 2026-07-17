package com.alicious.streambox.presentation.screens.favorites

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.alicious.streambox.domain.model.Channel
import com.alicious.streambox.presentation.components.ChannelLogo
import com.alicious.streambox.presentation.components.EmptyStateBlock
import com.alicious.streambox.presentation.theme.StreamBoxColors
import com.alicious.streambox.resources.Res
import com.alicious.streambox.resources.favorites_title
import com.alicious.streambox.resources.no_favorites_body
import com.alicious.streambox.resources.no_favorites_title
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun FavoritesScreen(
    onPlayChannel: (channelId: String) -> Unit,
    onOpenPaywall: () -> Unit = {},
    viewModel: FavoritesViewModel = koinViewModel(),
) {
    val favorites by viewModel.favorites.collectAsStateWithLifecycle()
    val paywallRequested by viewModel.paywallRequested.collectAsStateWithLifecycle()

    LaunchedEffect(paywallRequested) {
        if (paywallRequested) {
            viewModel.consumePaywallRequest()
            onOpenPaywall()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(StreamBoxColors.Bg)
            .statusBarsPadding(),
    ) {
        Text(
            text = stringResource(Res.string.favorites_title),
            style = MaterialTheme.typography.headlineMedium,
            color = StreamBoxColors.Text,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
        )

        if (favorites.isEmpty()) {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.Center,
            ) {
                EmptyStateBlock(
                    title = stringResource(Res.string.no_favorites_title),
                    body = stringResource(Res.string.no_favorites_body),
                )
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(favorites, key = { it.id }) { channel ->
                    FavoriteRow(
                        channel = channel,
                        onClick = { onPlayChannel(channel.id) },
                        onToggle = { viewModel.toggleFavorite(channel) },
                    )
                }
            }
        }
    }
}

@Composable
private fun FavoriteRow(
    channel: Channel,
    onClick: () -> Unit,
    onToggle: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(StreamBoxColors.Surface, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ChannelLogo(
            logoUrl = channel.logoUrl,
            channelName = channel.name,
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(channel.name, style = MaterialTheme.typography.titleMedium, color = StreamBoxColors.Text, maxLines = 2)
        }
        IconButton(
            onClick = onToggle,
            modifier = Modifier.size(48.dp),
        ) {
            Icon(
                imageVector = Icons.Filled.Star,
                contentDescription = null,
                tint = StreamBoxColors.Teal,
                modifier = Modifier.size(28.dp),
            )
        }
    }
}
