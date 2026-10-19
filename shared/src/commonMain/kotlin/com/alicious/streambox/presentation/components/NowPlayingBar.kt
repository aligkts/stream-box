package com.alicious.streambox.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.alicious.streambox.presentation.theme.StreamBoxColors
import com.alicious.streambox.resources.Res
import com.alicious.streambox.resources.now_playing_cast
import com.alicious.streambox.resources.now_playing_next
import com.alicious.streambox.resources.now_playing_pause
import com.alicious.streambox.resources.now_playing_play
import com.alicious.streambox.resources.now_playing_stop
import com.alicious.streambox.resources.player_on_car
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

/** Mini player for list screens. Renders nothing while nothing is playing. */
@Composable
fun NowPlayingBar(
    onOpenChannel: (channelId: String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: NowPlayingBarViewModel = koinViewModel(),
    onOpenLocalVideo: (String) -> Unit = {},
    /** Opens the player on the running media-server item (it is adopted, not restarted). */
    onOpenServerItem: () -> Unit = {},
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    if (!state.visible) return
    val channelId = state.channelId
    val localVideoId = state.localVideoId
    val serverItemId = state.serverItemId

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(StreamBoxColors.Surface2)
            .clickable(enabled = channelId != null || localVideoId != null || serverItemId != null) {
                when {
                    localVideoId != null -> onOpenLocalVideo(localVideoId)
                    serverItemId != null -> onOpenServerItem()
                    else -> channelId?.let(onOpenChannel)
                }
            }
            .padding(start = 10.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val title = state.title ?: stringResource(Res.string.now_playing_cast)
        ChannelLogo(logoUrl = state.logoUrl, channelName = title, size = 40.dp)
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                color = StreamBoxColors.Text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (state.onCar) {
                Text(
                    text = stringResource(Res.string.player_on_car),
                    style = MaterialTheme.typography.bodySmall,
                    color = StreamBoxColors.Teal,
                    maxLines = 1,
                )
            }
        }
        IconButton(onClick = viewModel::togglePlayPause) {
            Icon(
                imageVector = if (state.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                contentDescription = stringResource(
                    if (state.playing) Res.string.now_playing_pause else Res.string.now_playing_play,
                ),
                tint = StreamBoxColors.Text,
            )
        }
        if (state.hasNext) {
            IconButton(onClick = viewModel::next) {
                Icon(
                    imageVector = Icons.Filled.SkipNext,
                    contentDescription = stringResource(Res.string.now_playing_next),
                    tint = StreamBoxColors.Text,
                )
            }
        }
        IconButton(onClick = viewModel::stop) {
            Icon(
                imageVector = Icons.Filled.Close,
                contentDescription = stringResource(Res.string.now_playing_stop),
                tint = StreamBoxColors.Muted,
            )
        }
    }
}
