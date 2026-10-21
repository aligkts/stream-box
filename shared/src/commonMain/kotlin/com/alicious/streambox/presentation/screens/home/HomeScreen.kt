package com.alicious.streambox.presentation.screens.home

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.alicious.streambox.domain.model.Playlist
import com.alicious.streambox.domain.model.SourceType
import com.alicious.streambox.presentation.components.EmptyStateBlock
import com.alicious.streambox.presentation.components.SourceBadge
import com.alicious.streambox.presentation.components.WaveMark
import com.alicious.streambox.presentation.theme.StreamBoxColors
import com.alicious.streambox.resources.Res
import com.alicious.streambox.resources.add_playlist
import com.alicious.streambox.resources.app_name
import com.alicious.streambox.resources.cancel
import com.alicious.streambox.resources.channels_count
import com.alicious.streambox.resources.delete
import com.alicious.streambox.resources.delete_playlist_body
import com.alicious.streambox.resources.delete_playlist_title
import com.alicious.streambox.resources.media_library
import com.alicious.streambox.resources.my_playlists
import com.alicious.streambox.resources.browser_title
import com.alicious.streambox.resources.search_title
import com.alicious.streambox.resources.videos_entry_body
import com.alicious.streambox.resources.videos_title
import com.alicious.streambox.resources.no_playlists_body
import com.alicious.streambox.resources.no_playlists_title
import org.jetbrains.compose.resources.stringResource
import com.alicious.streambox.domain.playlist.StartupRefreshState
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun HomeScreen(
    onAddPlaylist: () -> Unit,
    onOpenPlaylist: (playlistId: String) -> Unit,
    /** A Jellyfin/Emby source holds no channels: it opens its Library instead. */
    onOpenLibrary: (playlistId: String) -> Unit,
    /** Null hides the My videos entry (platforms without local videos). */
    onOpenVideos: (() -> Unit)? = null,
    /** Null hides the search icon in the top bar. */
    onOpenSearch: (() -> Unit)? = null,
    onOpenBrowser: (() -> Unit)? = null,
    viewModel: HomeViewModel = koinViewModel(),
) {
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    val startupRefresh by viewModel.startupRefreshState.collectAsStateWithLifecycle()
    val pendingDelete by viewModel.pendingDelete.collectAsStateWithLifecycle()

    pendingDelete?.let { playlist ->
        AlertDialog(
            onDismissRequest = viewModel::cancelDelete,
            title = { Text(stringResource(Res.string.delete_playlist_title)) },
            text = {
                Text(stringResource(Res.string.delete_playlist_body, playlist.name))
            },
            confirmButton = {
                TextButton(onClick = viewModel::confirmDelete) {
                    Text(stringResource(Res.string.delete), color = StreamBoxColors.Red)
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::cancelDelete) {
                    Text(stringResource(Res.string.cancel), color = StreamBoxColors.Teal)
                }
            },
            containerColor = StreamBoxColors.Surface,
            titleContentColor = StreamBoxColors.Text,
            textContentColor = StreamBoxColors.Sub,
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(StreamBoxColors.Bg),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                WaveMark(size = 22.dp)
                Text(
                    text = stringResource(Res.string.app_name),
                    style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                    color = StreamBoxColors.Text,
                    modifier = Modifier.weight(1f),
                )
                onOpenBrowser?.let { open ->
                    IconButton(onClick = open) {
                        Icon(Icons.Filled.Language, contentDescription = stringResource(Res.string.browser_title), tint = StreamBoxColors.Text)
                    }
                }
                onOpenSearch?.let { open ->
                    IconButton(onClick = open) {
                        Icon(
                            imageVector = Icons.Filled.Search,
                            contentDescription = stringResource(Res.string.search_title),
                            tint = StreamBoxColors.Text,
                        )
                    }
                }
            }

            if (startupRefresh != StartupRefreshState.Idle) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        when (val status = startupRefresh) {
                            StartupRefreshState.WaitingForPlayback -> "Playlists will update after playback stops."
                            StartupRefreshState.Refreshing -> "Refreshing playlists…"
                            is StartupRefreshState.Updated -> "Updated ${status.count} playlists."
                            StartupRefreshState.Failed -> "Couldn’t update playlists. Saved channels are still available."
                            StartupRefreshState.Idle -> ""
                        }, modifier = Modifier.weight(1f), color = StreamBoxColors.Sub,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (startupRefresh is StartupRefreshState.Updated || startupRefresh == StartupRefreshState.Failed) {
                        TextButton(onClick = viewModel::dismissStartupRefresh) { Text("Dismiss", color = StreamBoxColors.Teal) }
                    }
                }
            }
            onOpenVideos?.let { open -> VideosEntryRow(onClick = open) }

            if (playlists.isEmpty()) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.Center,
                ) {
                    EmptyStateBlock(
                        title = stringResource(Res.string.no_playlists_title),
                        body = stringResource(Res.string.no_playlists_body),
                        cta = stringResource(Res.string.add_playlist),
                        onCta = onAddPlaylist,
                    )
                }
            } else {
                Text(
                    text = stringResource(Res.string.my_playlists),
                    style = MaterialTheme.typography.labelMedium,
                    color = StreamBoxColors.Muted,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
                LazyColumn(
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(playlists, key = { it.id }) { playlist ->
                        PlaylistRow(
                            playlist = playlist,
                            onClick = {
                                if (playlist.sourceType == SourceType.MEDIA_SERVER) onOpenLibrary(playlist.id)
                                else onOpenPlaylist(playlist.id)
                            },
                            onDelete = { viewModel.requestDelete(playlist) },
                        )
                    }
                    item { Spacer(modifier = Modifier.height(88.dp)) }
                }
            }
        }

        FloatingActionButton(
            onClick = onAddPlaylist,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 20.dp, bottom = 20.dp),
            shape = CircleShape,
            containerColor = StreamBoxColors.Teal,
            contentColor = StreamBoxColors.Bg,
        ) {
            Text("+", style = MaterialTheme.typography.headlineMedium, color = StreamBoxColors.Bg)
        }
    }
}

@Composable
private fun VideosEntryRow(onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 4.dp)
            .background(StreamBoxColors.Surface, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(Icons.Filled.Movie, contentDescription = null, tint = StreamBoxColors.Teal)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(Res.string.videos_title),
                style = MaterialTheme.typography.titleMedium,
                color = StreamBoxColors.Text,
            )
            Text(
                text = stringResource(Res.string.videos_entry_body),
                style = MaterialTheme.typography.bodySmall,
                color = StreamBoxColors.Sub,
            )
        }
    }
}

@Composable
private fun PlaylistRow(
    playlist: Playlist,
    onClick: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(StreamBoxColors.Surface, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .background(StreamBoxColors.Surface2, RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center,
        ) {
            WaveMark(size = 22.dp)
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = playlist.name,
                style = MaterialTheme.typography.titleMedium,
                color = StreamBoxColors.Text,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = if (playlist.sourceType == SourceType.MEDIA_SERVER) {
                    stringResource(Res.string.media_library)
                } else {
                    stringResource(Res.string.channels_count, playlist.channelCount.toInt())
                },
                style = MaterialTheme.typography.bodySmall,
                color = StreamBoxColors.Sub,
            )
        }
        SourceBadge(playlist.sourceType, playlist.mediaServerKind)
        IconButton(onClick = onDelete) {
            Icon(
                imageVector = Icons.Filled.Delete,
                contentDescription = stringResource(Res.string.delete),
                tint = StreamBoxColors.Muted,
            )
        }
    }
}
