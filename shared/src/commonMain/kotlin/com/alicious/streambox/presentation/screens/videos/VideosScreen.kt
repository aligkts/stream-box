package com.alicious.streambox.presentation.screens.videos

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.alicious.streambox.domain.model.LocalVideo
import com.alicious.streambox.platform.ImportStatus
import com.alicious.streambox.presentation.components.NowPlayingBar
import com.alicious.streambox.presentation.components.StreamBoxBackButton
import com.alicious.streambox.presentation.theme.StreamBoxColors
import com.alicious.streambox.resources.Res
import com.alicious.streambox.resources.cancel
import com.alicious.streambox.resources.delete
import com.alicious.streambox.resources.videos_add_files
import com.alicious.streambox.resources.videos_add_photos
import com.alicious.streambox.resources.videos_delete_body
import com.alicious.streambox.resources.videos_empty
import com.alicious.streambox.resources.videos_import_failed
import com.alicious.streambox.resources.videos_importing
import com.alicious.streambox.resources.videos_playing
import com.alicious.streambox.resources.videos_title
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun VideosScreen(
    onBack: () -> Unit,
    onOpenLocalVideo: (String) -> Unit,
    onOpenChannel: (String) -> Unit,
    onOpenServerItem: () -> Unit = {},
    viewModel: VideosViewModel = koinViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var pendingDelete by remember { mutableStateOf<LocalVideo?>(null) }

    pendingDelete?.let { video ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            text = { Text(stringResource(Res.string.videos_delete_body, video.title)) },
            confirmButton = {
                TextButton(onClick = { viewModel.delete(video); pendingDelete = null }) {
                    Text(stringResource(Res.string.delete), color = StreamBoxColors.Red)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text(stringResource(Res.string.cancel), color = StreamBoxColors.Teal)
                }
            },
            containerColor = StreamBoxColors.Surface,
        )
    }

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
                text = stringResource(Res.string.videos_title),
                style = MaterialTheme.typography.titleLarge,
                color = StreamBoxColors.Text,
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            AddButton(Icons.Filled.Folder, stringResource(Res.string.videos_add_files), Modifier.weight(1f)) {
                viewModel.pickFromFiles()
            }
            AddButton(Icons.Filled.PhotoLibrary, stringResource(Res.string.videos_add_photos), Modifier.weight(1f)) {
                viewModel.pickFromPhotos()
            }
        }

        when (state.importStatus) {
            ImportStatus.IMPORTING -> Note(stringResource(Res.string.videos_importing), busy = true)
            ImportStatus.FAILED -> Note(stringResource(Res.string.videos_import_failed), busy = false)
            ImportStatus.IDLE -> Unit
        }

        if (state.videos.isEmpty()) {
            Text(
                text = stringResource(Res.string.videos_empty),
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
                items(state.videos, key = { it.id }) { video ->
                    VideoRow(
                        video = video,
                        playing = video.id == state.playingId,
                        enabled = true,
                        onClick = { viewModel.play(video); onOpenLocalVideo(video.id) },
                        onDelete = { pendingDelete = video },
                    )
                }
            }
        }

        NowPlayingBar(onOpenChannel = onOpenChannel, onOpenLocalVideo = onOpenLocalVideo, onOpenServerItem = onOpenServerItem)
    }
}

@Composable
private fun AddButton(icon: ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier = modifier
            .background(StreamBoxColors.Surface2, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = StreamBoxColors.Teal, modifier = Modifier.size(20.dp))
        Spacer(modifier = Modifier.size(8.dp))
        Text(label, style = MaterialTheme.typography.labelLarge, color = StreamBoxColors.Text)
    }
}

@Composable
private fun Note(text: String, busy: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (busy) {
            CircularProgressIndicator(modifier = Modifier.size(14.dp), color = StreamBoxColors.Teal, strokeWidth = 2.dp)
            Spacer(modifier = Modifier.size(8.dp))
        }
        Text(text, style = MaterialTheme.typography.bodySmall, color = StreamBoxColors.Muted)
    }
}

@Composable
private fun VideoRow(
    video: LocalVideo,
    playing: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(StreamBoxColors.Surface, RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(start = 14.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier.size(44.dp).background(StreamBoxColors.Surface2, RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Filled.Movie, contentDescription = null, tint = StreamBoxColors.Teal)
        }
        Spacer(modifier = Modifier.size(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = video.title,
                style = MaterialTheme.typography.titleMedium,
                color = StreamBoxColors.Text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = if (playing) stringResource(Res.string.videos_playing) else formatDuration(video.durationMillis),
                style = MaterialTheme.typography.bodySmall,
                fontWeight = if (playing) FontWeight.SemiBold else FontWeight.Normal,
                color = if (playing) StreamBoxColors.Teal else StreamBoxColors.Sub,
            )
            val progress = watchedFraction(video)
            if (progress > 0f) {
                Spacer(modifier = Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth().height(3.dp),
                    color = StreamBoxColors.Teal,
                    trackColor = StreamBoxColors.Surface3,
                )
            }
        }
        IconButton(onClick = onDelete) {
            Icon(Icons.Filled.Delete, contentDescription = stringResource(Res.string.delete), tint = StreamBoxColors.Muted)
        }
    }
}

internal fun watchedFraction(video: LocalVideo): Float =
    if (video.durationMillis <= 0) 0f else (video.positionMillis.toFloat() / video.durationMillis).coerceIn(0f, 1f)

internal fun formatDuration(millis: Long): String {
    val total = (millis / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    val mm = m.toString().padStart(2, '0')
    val ss = s.toString().padStart(2, '0')
    return if (h > 0) "$h:$mm:$ss" else "$m:$ss"
}
