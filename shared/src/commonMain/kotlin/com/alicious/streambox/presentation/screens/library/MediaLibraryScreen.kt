package com.alicious.streambox.presentation.screens.library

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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.alicious.streambox.data.mediaserver.MediaServerError
import com.alicious.streambox.domain.mediaserver.MediaNode
import com.alicious.streambox.domain.mediaserver.MediaNodeKind
import com.alicious.streambox.domain.mediaserver.subtitle
import com.alicious.streambox.presentation.components.NowPlayingBar
import com.alicious.streambox.presentation.components.StreamBoxBackButton
import com.alicious.streambox.presentation.components.StreamBoxGhostButton
import com.alicious.streambox.presentation.components.StreamBoxPrimaryButton
import com.alicious.streambox.presentation.screens.addsource.mediaServerErrorText
import com.alicious.streambox.presentation.theme.StreamBoxColors
import com.alicious.streambox.resources.Res
import com.alicious.streambox.resources.media_library_continue
import com.alicious.streambox.resources.media_library_empty
import com.alicious.streambox.resources.media_library_load_more
import com.alicious.streambox.resources.media_library_password
import com.alicious.streambox.resources.media_library_sign_in_again
import com.alicious.streambox.resources.media_library_sign_in_hint
import com.alicious.streambox.resources.player_retry
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

/** Browses one on-demand library (Jellyfin/Emby, or an Xtream panel's movies and series). [onPlay] opens the player for what the session now plays. */
@OptIn(ExperimentalComposeUiApi::class)
@Suppress("DEPRECATION") // BackHandler is the only common back hook in this Compose version.
@Composable
fun MediaLibraryScreen(
    playlistId: String,
    onBack: () -> Unit,
    onPlay: () -> Unit,
    onOpenChannel: (String) -> Unit,
    onOpenLocalVideo: (String) -> Unit,
    viewModel: MediaLibraryViewModel = koinViewModel { parametersOf(playlistId) },
) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()

    // Back from the player (or the app): reload quietly so progress and resume positions are current.
    // The view model outlives this composition (it leaves while the player is on top), so it counts resumes.
    LifecycleResumeEffect(viewModel) {
        viewModel.onScreenResumed()
        onPauseOrDispose { }
    }

    // Inside the server, back goes up one level; at the root the screen pops.
    // TODO: move to NavigationEventHandler (navigationevent-compose) once it resolves for iOS; BackHandler is deprecated.
    BackHandler(enabled = ui.path.isNotEmpty()) { viewModel.back() }

    val play: (MediaNode) -> Unit = { node -> viewModel.play(node, onPlaying = onPlay) }
    val open: (MediaNode) -> Unit = { node -> if (node.playable) play(node) else viewModel.open(node) }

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
            StreamBoxBackButton(onClick = { if (!viewModel.back()) onBack() })
            Text(
                text = ui.path.lastOrNull()?.let { displayName(it) } ?: ui.title,
                style = MaterialTheme.typography.titleLarge,
                color = StreamBoxColors.Text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when {
                ui.signInRequired -> SignInAgain(ui, viewModel)
                ui.items.isEmpty() && ui.continueWatching.isEmpty() -> Status(ui, viewModel)
                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (ui.continueWatching.isNotEmpty()) {
                        item(key = "continue-header") { SectionLabel(stringResource(Res.string.media_library_continue)) }
                        items(ui.continueWatching, key = { "continue-${it.id}" }) { node ->
                            NodeRow(node, onClick = { play(node) })
                        }
                        item(key = "items-gap") { Spacer(modifier = Modifier.height(8.dp)) }
                    }
                    items(ui.items, key = { it.id }) { node -> NodeRow(node, onClick = { open(node) }) }
                    item(key = "footer") {
                        when {
                            ui.loading -> Busy()
                            ui.error != null -> ErrorBlock(ui.error!!, viewModel::retry)
                            ui.canLoadMore -> StreamBoxGhostButton(
                                text = stringResource(Res.string.media_library_load_more),
                                onClick = viewModel::loadMore,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                    }
                }
            }
        }

        NowPlayingBar(onOpenChannel = onOpenChannel, onOpenLocalVideo = onOpenLocalVideo, onOpenServerItem = onPlay)
    }
}

@Composable
private fun Status(ui: MediaLibraryUi, viewModel: MediaLibraryViewModel) {
    Column(modifier = Modifier.fillMaxSize().padding(20.dp)) {
        when {
            ui.loading -> Busy()
            ui.error != null -> ErrorBlock(ui.error, viewModel::retry)
            else -> Text(
                text = stringResource(Res.string.media_library_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = StreamBoxColors.Sub,
            )
        }
    }
}

@Composable
private fun SignInAgain(ui: MediaLibraryUi, viewModel: MediaLibraryViewModel) {
    Column(modifier = Modifier.fillMaxSize().padding(20.dp)) {
        Text(
            text = stringResource(Res.string.media_library_sign_in_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = StreamBoxColors.Sub,
        )
        Spacer(modifier = Modifier.height(16.dp))
        OutlinedTextField(
            value = ui.password,
            onValueChange = viewModel::onPasswordChange,
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(Res.string.media_library_password)) },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = StreamBoxColors.Teal,
                unfocusedBorderColor = StreamBoxColors.Surface3,
                focusedTextColor = StreamBoxColors.Text,
                unfocusedTextColor = StreamBoxColors.Text,
                focusedLabelColor = StreamBoxColors.Teal,
                unfocusedLabelColor = StreamBoxColors.Muted,
                cursorColor = StreamBoxColors.Teal,
            ),
        )
        // The ended session itself is what the hint says; only other failures (wrong password, unreachable) show.
        val error = ui.error?.takeIf { it != MediaServerError.SIGN_IN_AGAIN }
        if (error != null) {
            Spacer(modifier = Modifier.height(12.dp))
            Text(text = mediaServerErrorText(error), color = StreamBoxColors.Red, style = MaterialTheme.typography.bodySmall)
        }
        Spacer(modifier = Modifier.height(20.dp))
        if (ui.loading) {
            Busy()
        } else {
            StreamBoxPrimaryButton(
                text = stringResource(Res.string.media_library_sign_in_again),
                onClick = viewModel::signInAgain,
                enabled = ui.password.isNotEmpty(),
            )
        }
    }
}

@Composable
private fun ErrorBlock(error: MediaServerError, onRetry: () -> Unit) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Text(text = mediaServerErrorText(error), color = StreamBoxColors.Red, style = MaterialTheme.typography.bodySmall)
        Spacer(modifier = Modifier.height(12.dp))
        StreamBoxGhostButton(text = stringResource(Res.string.player_retry), onClick = onRetry)
    }
}

@Composable
private fun Busy() {
    Box(modifier = Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(modifier = Modifier.size(24.dp), color = StreamBoxColors.Teal, strokeWidth = 2.dp)
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = StreamBoxColors.Muted,
        modifier = Modifier.padding(vertical = 4.dp),
    )
}

@Composable
private fun NodeRow(node: MediaNode, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(StreamBoxColors.Surface, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier.size(44.dp).background(StreamBoxColors.Surface2, RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(node.kind.icon, contentDescription = null, tint = StreamBoxColors.Teal)
        }
        Spacer(modifier = Modifier.size(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = displayName(node),
                style = MaterialTheme.typography.titleMedium,
                color = StreamBoxColors.Text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val subtitle = listOfNotNull(node.seriesName?.takeIf { node.kind == MediaNodeKind.EPISODE }, node.subtitle)
                .joinToString("  ·  ")
            if (subtitle.isNotEmpty()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = StreamBoxColors.Sub,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            val progress = watchedFraction(node)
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
    }
}

private val MediaNodeKind.icon: ImageVector
    get() = when (this) {
        MediaNodeKind.LIBRARY -> Icons.Filled.VideoLibrary
        MediaNodeKind.FOLDER, MediaNodeKind.SEASON -> Icons.Filled.Folder
        MediaNodeKind.SERIES, MediaNodeKind.EPISODE -> Icons.Filled.Tv
        MediaNodeKind.MOVIE, MediaNodeKind.VIDEO -> Icons.Filled.Movie
    }

/** A thin bar shows only for a started item with a known length. */
internal fun watchedFraction(node: MediaNode): Float =
    if (node.positionMillis <= 0 || node.durationMillis <= 0) 0f
    else (node.positionMillis.toFloat() / node.durationMillis).coerceIn(0f, 1f)
