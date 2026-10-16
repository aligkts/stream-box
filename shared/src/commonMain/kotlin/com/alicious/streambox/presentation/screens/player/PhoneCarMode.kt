package com.alicious.streambox.presentation.screens.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.alicious.streambox.platform.setLandscapeLocked
import com.alicious.streambox.player.PipSession
import com.alicious.streambox.player.PlaybackState
import com.alicious.streambox.presentation.components.ChannelLogo
import com.alicious.streambox.presentation.theme.StreamBoxColors

/** Audio controls only. Uses the same session as the ordinary player and car display. */
@Composable
internal fun PhoneCarMode(
    ui: PlayerUiState,
    playback: PlaybackState,
    viewModel: PlayerViewModel,
    onBack: () -> Unit,
) {
    DisposableEffect(Unit) {
        PipSession.active = false
        setLandscapeLocked(true)
        onDispose { setLandscapeLocked(ui.landscapeLocked) }
    }
    Column(
        Modifier.fillMaxSize().background(StreamBoxColors.Bg).safeDrawingPadding()
            .verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Car mode", style = MaterialTheme.typography.titleLarge, color = Color.White, modifier = Modifier.weight(1f))
            TextButton(onClick = { viewModel.setCarMode(false) }, modifier = Modifier.heightIn(min = 56.dp)) { Text("Exit Car mode") }
            TextButton(onClick = { viewModel.stop(); viewModel.setCarMode(false); onBack() }, modifier = Modifier.heightIn(min = 56.dp)) { Text("Stop") }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            ChannelLogo(ui.channel?.logoUrl, ui.channel?.name.orEmpty(), size = 48.dp)
            Column {
                Text(ui.channel?.name.orEmpty(), color = Color.White, style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (ui.carConnected) "Playing on car" else "Audio only", color = StreamBoxColors.Teal)
            }
        }
        if (playback is PlaybackState.Error) {
            Text(ui.friendlyError ?: "Could not play this channel.", color = Color.White)
            Button(onClick = viewModel::retry, modifier = Modifier.heightIn(min = 64.dp)) { Text("Retry") }
        } else {
            if (playback == PlaybackState.Buffering || playback == PlaybackState.Idle) {
                Text("Loading…", color = StreamBoxColors.Sub)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
                FilledTonalIconButton(onClick = viewModel::playPrevious, enabled = ui.hasPrevious, modifier = Modifier.size(80.dp)) {
                    Icon(Icons.Filled.SkipPrevious, "Previous channel", Modifier.size(44.dp))
                }
                FilledIconButton(onClick = viewModel::togglePlayPause, modifier = Modifier.size(96.dp)) {
                    Icon(if (playback == PlaybackState.Playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        if (playback == PlaybackState.Playing) "Pause" else "Play", Modifier.size(56.dp))
                }
                FilledTonalIconButton(onClick = viewModel::playNext, enabled = ui.hasNext, modifier = Modifier.size(80.dp)) {
                    Icon(Icons.Filled.SkipNext, "Next channel", Modifier.size(44.dp))
                }
            }
        }
        TextButton(onClick = viewModel::toggleMute, modifier = Modifier.heightIn(min = 56.dp)) {
            Text(if (ui.muted) "Unmute" else "Mute")
        }
    }
}
