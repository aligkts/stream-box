package com.alicious.streambox.presentation.screens.search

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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.alicious.streambox.domain.model.LocalVideo
import com.alicious.streambox.domain.search.ChannelHit
import com.alicious.streambox.presentation.components.ChannelLogo
import com.alicious.streambox.presentation.components.NowPlayingBar
import com.alicious.streambox.presentation.components.StreamBoxBackButton
import com.alicious.streambox.presentation.screens.videos.formatDuration
import com.alicious.streambox.presentation.theme.StreamBoxColors
import com.alicious.streambox.resources.Res
import com.alicious.streambox.resources.search_channels
import com.alicious.streambox.resources.search_empty
import com.alicious.streambox.resources.search_hint
import com.alicious.streambox.resources.search_title
import com.alicious.streambox.resources.search_too_short
import com.alicious.streambox.resources.search_videos
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun SearchScreen(
    onBack: () -> Unit,
    /** Opens the player for a channel this screen already started, so the player adopts it and keeps its queue. */
    onPlayChannel: (String) -> Unit,
    onOpenChannel: (String) -> Unit,
    onOpenLocalVideo: (String) -> Unit,
    onOpenServerItem: () -> Unit = {},
    viewModel: SearchViewModel = koinViewModel(),
) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(StreamBoxColors.Bg)
            .statusBarsPadding(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StreamBoxBackButton(onClick = onBack)
            Text(
                text = stringResource(Res.string.search_title),
                style = MaterialTheme.typography.titleLarge,
                color = StreamBoxColors.Text,
            )
        }

        OutlinedTextField(
            value = ui.query,
            onValueChange = viewModel::onQuery,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .focusRequester(focus),
            placeholder = { Text(stringResource(Res.string.search_hint)) },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = StreamBoxColors.Sub) },
            trailingIcon = if (ui.searching) {
                { CircularProgressIndicator(modifier = Modifier.size(18.dp), color = StreamBoxColors.Teal, strokeWidth = 2.dp) }
            } else {
                null
            },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
        )

        val noResults = ui.channels.isEmpty() && ui.videos.isEmpty()
        val message = when {
            ui.tooShort -> stringResource(Res.string.search_too_short)
            noResults && ui.query.isNotBlank() && !ui.searching -> stringResource(Res.string.search_empty)
            else -> null
        }

        if (message != null) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = StreamBoxColors.Sub,
                modifier = Modifier.padding(20.dp).weight(1f),
            )
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (ui.channels.isNotEmpty()) {
                    item(key = "header-channels") { SectionHeader(stringResource(Res.string.search_channels)) }
                    items(ui.channels, key = { "c-${it.channel.id}" }) { hit ->
                        ChannelHitRow(hit, onClick = { viewModel.playChannel(hit); onPlayChannel(hit.channel.id) })
                    }
                }
                if (ui.videos.isNotEmpty()) {
                    item(key = "header-videos") { SectionHeader(stringResource(Res.string.search_videos)) }
                    items(ui.videos, key = { "v-${it.id}" }) { video ->
                        VideoHitRow(video, onClick = { viewModel.playVideo(video); onOpenLocalVideo(video.id) })
                    }
                }
            }
        }

        NowPlayingBar(onOpenChannel = onOpenChannel, onOpenLocalVideo = onOpenLocalVideo, onOpenServerItem = onOpenServerItem)
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        color = StreamBoxColors.Muted,
        modifier = Modifier.padding(top = 8.dp, bottom = 2.dp),
    )
}

@Composable
private fun ChannelHitRow(hit: ChannelHit, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(StreamBoxColors.Surface, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ChannelLogo(logoUrl = hit.channel.logoUrl, channelName = hit.channel.name)
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = hit.channel.name,
                style = MaterialTheme.typography.titleSmall,
                color = StreamBoxColors.Text,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (hit.playlistName.isNotEmpty()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = hit.playlistName,
                    style = MaterialTheme.typography.bodySmall,
                    color = StreamBoxColors.Sub,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun VideoHitRow(video: LocalVideo, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(StreamBoxColors.Surface, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier.size(44.dp).background(StreamBoxColors.Surface2, RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Filled.Movie, contentDescription = null, tint = StreamBoxColors.Teal)
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = video.title,
                style = MaterialTheme.typography.titleSmall,
                color = StreamBoxColors.Text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = formatDuration(video.durationMillis),
                style = MaterialTheme.typography.bodySmall,
                color = StreamBoxColors.Sub,
            )
        }
    }
}
