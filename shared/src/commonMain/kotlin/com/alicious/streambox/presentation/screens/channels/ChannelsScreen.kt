package com.alicious.streambox.presentation.screens.channels

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.alicious.streambox.domain.model.Channel
import com.alicious.streambox.presentation.components.ChannelLogo
import com.alicious.streambox.presentation.components.NowPlayingBar
import com.alicious.streambox.presentation.components.StreamBoxBackButton
import com.alicious.streambox.presentation.theme.StreamBoxColors
import com.alicious.streambox.resources.Res
import com.alicious.streambox.resources.category_all
import com.alicious.streambox.resources.channels
import com.alicious.streambox.resources.channels_count
import com.alicious.streambox.resources.channels_hidden
import com.alicious.streambox.resources.channels_movies_series
import com.alicious.streambox.resources.channels_hidden_hide
import com.alicious.streambox.resources.channels_hidden_show
import com.alicious.streambox.resources.channels_hidden_showing
import com.alicious.streambox.resources.channels_xtream_health
import com.alicious.streambox.resources.channels_xtream_health_body
import com.alicious.streambox.resources.search
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

@Composable
fun ChannelsScreen(
    playlistId: String,
    onBack: () -> Unit,
    onPlayChannel: (channelId: String) -> Unit,
    onOpenLocalVideo: (String) -> Unit = {},
    onOpenServerItem: () -> Unit = {},
    onOpenMoviesAndSeries: () -> Unit = {},
    viewModel: ChannelsViewModel = koinViewModel { parametersOf(playlistId) },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(StreamBoxColors.Bg)
            .statusBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StreamBoxBackButton(onClick = onBack)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = state.playlist?.name ?: stringResource(Res.string.channels),
                    style = MaterialTheme.typography.titleLarge,
                    color = StreamBoxColors.Text,
                )
                Text(
                    text = stringResource(Res.string.channels_count, state.totalCount),
                    style = MaterialTheme.typography.bodySmall,
                    color = StreamBoxColors.Muted,
                )
            }
            if (state.showsMoviesAndSeries) {
                TextButton(onClick = onOpenMoviesAndSeries) {
                    Icon(Icons.Filled.Movie, contentDescription = null, tint = StreamBoxColors.Teal, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(text = stringResource(Res.string.channels_movies_series), color = StreamBoxColors.Teal)
                }
            }
        }

        OutlinedTextField(
            value = state.query,
            onValueChange = viewModel::onQueryChange,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            placeholder = { Text(stringResource(Res.string.search)) },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
        )

        state.xtreamHealth?.let { toggle ->
            XtreamHealthRow(enabled = toggle.enabled, onChange = viewModel::setXtreamHealth)
        }

        if (state.categories.isNotEmpty()) {
            Spacer(modifier = Modifier.height(10.dp))
            LazyRow(
                contentPadding = PaddingValues(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item {
                    CategoryChip(
                        label = stringResource(Res.string.category_all),
                        count = state.totalCount,
                        selected = state.selectedCategoryId == null,
                        onClick = { viewModel.onCategorySelected(null) },
                    )
                }
                items(state.categories, key = { it.id }) { category ->
                    CategoryChip(
                        label = category.name,
                        count = state.categoryCounts[category.id] ?: 0,
                        selected = state.selectedCategoryId == category.id,
                        onClick = { viewModel.onCategorySelected(category.id) },
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        if (state.hiddenCount > 0 || state.showingHidden) {
            HiddenChannelsNote(
                hiddenCount = state.hiddenCount,
                showing = state.showingHidden,
                onToggle = viewModel::toggleShowHidden,
            )
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(state.channels, key = { it.id }) { channel ->
                ChannelRow(
                    channel = channel,
                    onClick = { onPlayChannel(channel.id) },
                    onToggleFavorite = { viewModel.toggleFavorite(channel) },
                )
            }
        }

        NowPlayingBar(onOpenChannel = onPlayChannel, onOpenLocalVideo = onOpenLocalVideo, onOpenServerItem = onOpenServerItem)
    }
}

@Composable
private fun XtreamHealthRow(enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(Res.string.channels_xtream_health),
                style = MaterialTheme.typography.bodyMedium,
                color = StreamBoxColors.Text,
            )
            Text(
                text = stringResource(Res.string.channels_xtream_health_body),
                style = MaterialTheme.typography.bodySmall,
                color = StreamBoxColors.Muted,
            )
        }
        Switch(
            checked = enabled,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = StreamBoxColors.Bg,
                checkedTrackColor = StreamBoxColors.Teal,
                uncheckedThumbColor = StreamBoxColors.Text,
                uncheckedTrackColor = StreamBoxColors.Surface4,
                uncheckedBorderColor = StreamBoxColors.Line2,
            ),
        )
    }
}

@Composable
private fun HiddenChannelsNote(
    hiddenCount: Int,
    showing: Boolean,
    onToggle: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = if (showing) {
                stringResource(Res.string.channels_hidden_showing)
            } else {
                stringResource(Res.string.channels_hidden, hiddenCount)
            },
            style = MaterialTheme.typography.bodySmall,
            color = StreamBoxColors.Muted,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = stringResource(if (showing) Res.string.channels_hidden_hide else Res.string.channels_hidden_show),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = StreamBoxColors.Teal,
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .clickable(onClick = onToggle)
                .padding(horizontal = 10.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun CategoryChip(
    label: String,
    count: Int,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val bg = if (selected) StreamBoxColors.Teal else StreamBoxColors.Surface2
    val labelColor = if (selected) StreamBoxColors.Bg else StreamBoxColors.Sub
    val badgeBg = if (selected) StreamBoxColors.TealDim2 else StreamBoxColors.Surface3
    val badgeColor = if (selected) StreamBoxColors.Bg else StreamBoxColors.Muted

    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = labelColor,
        )
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(badgeBg)
                .padding(horizontal = 8.dp, vertical = 3.dp),
        ) {
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.labelMedium,
                color = badgeColor,
            )
        }
    }
}

@Composable
private fun ChannelRow(
    channel: Channel,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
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
            Text(
                text = channel.name,
                style = MaterialTheme.typography.titleSmall,
                color = StreamBoxColors.Text,
                maxLines = 2,
            )
        }
        IconButton(
            onClick = onToggleFavorite,
            modifier = Modifier.size(48.dp),
        ) {
            Icon(
                imageVector = if (channel.isFavorite) Icons.Filled.Star else Icons.Outlined.StarOutline,
                contentDescription = null,
                tint = if (channel.isFavorite) StreamBoxColors.Teal else StreamBoxColors.Sub,
                modifier = Modifier.size(28.dp),
            )
        }
    }
}
