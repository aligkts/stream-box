package com.alicious.streambox.presentation.screens.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.ScreenLockRotation
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.alicious.streambox.presentation.screens.videos.formatDuration
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.alicious.streambox.player.PlaybackState
import com.alicious.streambox.player.PipSession
import com.alicious.streambox.player.AirPlayButton
import com.alicious.streambox.player.StreamPlayerSurface
import com.alicious.streambox.presentation.components.ChannelLogo
import com.alicious.streambox.resources.player_back_to_car
import com.alicious.streambox.resources.player_on_car
import com.alicious.streambox.resources.player_watch_on_phone
import com.alicious.streambox.presentation.components.StreamBoxBackButton
import com.alicious.streambox.presentation.theme.StreamBoxColors
import com.alicious.streambox.resources.Res
import com.alicious.streambox.resources.cancel
import com.alicious.streambox.resources.player_error_generic
import com.alicious.streambox.resources.player_landscape_lock
import com.alicious.streambox.resources.player_landscape_locked
import com.alicious.streambox.resources.player_mute
import com.alicious.streambox.resources.player_next
import com.alicious.streambox.resources.player_pip
import com.alicious.streambox.resources.player_previous
import com.alicious.streambox.resources.player_retry
import com.alicious.streambox.resources.player_rotation_unlocked
import com.alicious.streambox.resources.player_sleep_ended
import com.alicious.streambox.resources.player_sleep_off
import com.alicious.streambox.resources.player_sleep_started
import com.alicious.streambox.resources.player_sleep_timer
import com.alicious.streambox.resources.player_sleep_timer_15
import com.alicious.streambox.resources.player_sleep_timer_30
import com.alicious.streambox.resources.player_sleep_timer_45
import com.alicious.streambox.resources.player_sleep_timer_60
import com.alicious.streambox.resources.player_sleep_timer_off
import com.alicious.streambox.resources.player_sleep_timer_title
import com.alicious.streambox.resources.player_subtitles
import com.alicious.streambox.resources.player_subtitles_add
import com.alicious.streambox.resources.player_subtitles_added
import com.alicious.streambox.resources.player_subtitles_failed
import com.alicious.streambox.resources.player_subtitles_file
import com.alicious.streambox.resources.player_subtitles_off
import com.alicious.streambox.resources.player_subtitles_remove
import com.alicious.streambox.resources.player_unmute
import com.alicious.streambox.player.LiveCaptionPlatform
import com.alicious.streambox.player.SubtitleTrack
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

@Composable
fun PlayerScreen(
    channelId: String,
    onBack: () -> Unit,
    localVideoId: String? = null,
    /** Adopt what the session already plays (a media-server item started from the Library) and start nothing. */
    resumeSession: Boolean = false,
    viewModel: PlayerViewModel = koinViewModel { parametersOf(channelId, localVideoId, resumeSession) },
) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val playback by viewModel.playbackState.collectAsStateWithLifecycle()

    val remote = ui.mode == PlayerMode.Remote

    if (ui.carMode) {
        PhoneCarMode(ui, playback, viewModel, onBack)
        return
    }

    if (ui.backupEditorChannelId != null) BackupStreamDialog(ui, viewModel)

    DisposableEffect(remote, ui.usingCompatibility) {
        // No picture on the phone while it is a remote, so there is nothing to put in PiP.
        PipSession.active = !remote && !ui.usingCompatibility
        onDispose { PipSession.active = false }
    }

    LaunchedEffect(ui.controlsVisible, playback, ui.sleepMenuVisible, ui.subtitleMenuVisible) {
        if (ui.controlsVisible && !ui.sleepMenuVisible && !ui.subtitleMenuVisible && playback is PlaybackState.Playing) {
            delay(3_500)
            viewModel.hideControls()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
            ) {
                viewModel.toggleControls()
            },
    ) {
        if (remote) {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .offset(y = (-170).dp)
                    .padding(horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                ChannelLogo(
                    logoUrl = ui.channel?.logoUrl,
                    channelName = ui.title,
                    size = 96.dp,
                )
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = stringResource(Res.string.player_on_car),
                    color = StreamBoxColors.Teal,
                    style = MaterialTheme.typography.labelLarge,
                )
            }
            TextButton(
                enabled = !ui.usingCompatibility,
                onClick = { viewModel.setWatchOnPhone(true) },
                modifier = Modifier
                    .align(Alignment.Center)
                    .offset(y = 110.dp),
            ) {
                Text(if (ui.usingCompatibility) "Use default player on car to watch on phone" else stringResource(Res.string.player_watch_on_phone), color = Color.White)
            }
        } else if (playback !is PlaybackState.Error && playback != PlaybackState.Idle) {
            StreamPlayerSurface(
                player = viewModel.player,
                modifier = Modifier.fillMaxSize(),
            )
            val overlayChrome = playerChrome(ui.controlsVisible, playback, ui.mode)
            SubtitleOverlay(
                text = ui.subtitleCue,
                controlsVisible = overlayChrome.transport,
                hasSeekBar = ui.seekable,
                maxLines = if (ui.liveCaptionState.active) 2 else 3,
            )
        }

        when (playback) {
            is PlaybackState.Buffering, PlaybackState.Idle -> {
                CircularProgressIndicator(
                    modifier = Modifier.align(Alignment.Center),
                    color = StreamBoxColors.Teal,
                )
            }
            is PlaybackState.Error -> {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = ui.friendlyError ?: stringResource(Res.string.player_error_generic),
                        color = Color.White,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    TextButton(onClick = viewModel::retry) {
                        Text(stringResource(Res.string.player_retry), color = StreamBoxColors.Teal)
                    }
                    if (ui.compatibilityAvailable && !ui.carConnected) {
                        CompatibilityButton(ui.usingCompatibility, viewModel::toggleCompatibilityEngine)
                    }
                }
            }
            else -> Unit
        }

        ui.status?.let { status ->
            Text(
                text = statusLabel(status),
                color = Color.White,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 56.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color.Black.copy(alpha = 0.7f))
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            )
        }

        val chrome = playerChrome(ui.controlsVisible, playback, ui.mode)

        if (chrome.topBar) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Black.copy(alpha = 0.75f), Color.Transparent),
                        ),
                    )
                    .statusBarsPadding()
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StreamBoxBackButton(onClick = onBack, tint = Color.White)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = ui.title,
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                    )
                    ui.sleepRemainingLabel?.let { remaining ->
                        Text(
                            text = remaining,
                            color = StreamBoxColors.Teal,
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                    if (!remote) ui.compatibilityNotice?.let { notice ->
                        Text(
                            text = notice,
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 3, // "Picture in Picture is off" must not be cut off in portrait
                        )
                    }
                }
                if (ui.channel != null) IconButton(onClick = viewModel::openBackups) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "Backup stream URLs", tint = Color.White)
                }
                TextButton(onClick = { viewModel.setCarMode(true) }) {
                    Text("Car mode", color = StreamBoxColors.Teal)
                }
                if (!remote) IconButton(onClick = viewModel::toggleLandscapeLock) {
                    Icon(
                        imageVector = if (ui.landscapeLocked) {
                            Icons.Filled.ScreenLockRotation
                        } else {
                            Icons.Filled.ScreenRotation
                        },
                        contentDescription = stringResource(Res.string.player_landscape_lock),
                        tint = if (ui.landscapeLocked) StreamBoxColors.Teal else Color.White,
                    )
                }
                if (ui.subtitleTracks.isNotEmpty() || ui.canAddSubtitles || LiveCaptionPlatform.isSupported) {
                    IconButton(onClick = viewModel::openSubtitleMenu) {
                        Icon(
                            imageVector = Icons.Filled.ClosedCaption,
                            contentDescription = stringResource(Res.string.player_subtitles),
                            tint = if (ui.selectedSubtitleId != null || ui.liveCaptionState.active) StreamBoxColors.Teal else Color.White,
                        )
                    }
                }
                IconButton(onClick = viewModel::openSleepMenu) {
                    Icon(
                        imageVector = Icons.Filled.Timer,
                        contentDescription = stringResource(Res.string.player_sleep_timer),
                        tint = if (ui.sleepTimer != SleepTimerOption.Off) {
                            StreamBoxColors.Teal
                        } else {
                            Color.White
                        },
                    )
                }
                if (!remote && ui.carConnected) {
                    IconButton(onClick = { viewModel.setWatchOnPhone(false) }) {
                        Icon(
                            imageVector = Icons.Filled.DirectionsCar,
                            contentDescription = stringResource(Res.string.player_back_to_car),
                            tint = Color.White,
                        )
                    }
                }
                if (ui.airPlayVisible) AirPlayButton()
                if (!remote && ui.pipSupported) {
                    IconButton(onClick = viewModel::enterPip) {
                        Icon(
                            imageVector = Icons.Filled.PictureInPictureAlt,
                            contentDescription = stringResource(Res.string.player_pip),
                            tint = Color.White,
                        )
                    }
                }
            }
        }

        if (chrome.transport) {
            Row(
                modifier = Modifier.align(Alignment.Center),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(28.dp),
            ) {
                IconButton(
                    onClick = viewModel::playPrevious,
                    enabled = ui.hasPrevious,
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = if (ui.hasPrevious) 0.45f else 0.2f)),
                ) {
                    Icon(
                        imageVector = Icons.Filled.SkipPrevious,
                        contentDescription = stringResource(Res.string.player_previous),
                        tint = Color.White.copy(alpha = if (ui.hasPrevious) 1f else 0.35f),
                        modifier = Modifier.size(32.dp),
                    )
                }

                Box(
                    modifier = Modifier
                        .size(76.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.5f))
                        .clickable { viewModel.togglePlayPause() },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (playback is PlaybackState.Playing) {
                            Icons.Filled.Pause
                        } else {
                            Icons.Filled.PlayArrow
                        },
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(40.dp),
                    )
                }

                IconButton(
                    onClick = viewModel::playNext,
                    enabled = ui.hasNext,
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = if (ui.hasNext) 0.45f else 0.2f)),
                ) {
                    Icon(
                        imageVector = Icons.Filled.SkipNext,
                        contentDescription = stringResource(Res.string.player_next),
                        tint = Color.White.copy(alpha = if (ui.hasNext) 1f else 0.35f),
                        modifier = Modifier.size(32.dp),
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.75f)),
                        ),
                    )
                    .navigationBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 16.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (ui.seekable) {
                    val duration = ui.durationMillis!!
                    var dragging by remember(ui.localVideoId, ui.serverItemId) { mutableStateOf<Float?>(null) }
                    Column(Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(
                            "${formatDuration((dragging?.toLong() ?: ui.positionMillis).coerceIn(0, duration))} / ${formatDuration(duration)}",
                            color = Color.White,
                            style = MaterialTheme.typography.labelMedium,
                        )
                        Slider(
                            value = dragging ?: ui.positionMillis.coerceIn(0, duration).toFloat(),
                            onValueChange = { dragging = it },
                            onValueChangeFinished = { dragging?.let { viewModel.seekTo(it.toLong()) }; dragging = null },
                            valueRange = 0f..duration.toFloat(),
                        )
                    }
                }
                if (ui.compatibilityAvailable && !ui.carConnected) {
                    CompatibilityButton(ui.usingCompatibility, viewModel::toggleCompatibilityEngine)
                }
                IconButton(onClick = viewModel::toggleMute) {
                    Icon(
                        imageVector = if (ui.muted) {
                            Icons.AutoMirrored.Filled.VolumeOff
                        } else {
                            Icons.AutoMirrored.Filled.VolumeUp
                        },
                        contentDescription = stringResource(
                            if (ui.muted) Res.string.player_unmute else Res.string.player_mute,
                        ),
                        tint = Color.White,
                    )
                }
            }
        }

        if (ui.subtitleMenuVisible) SubtitleMenu(ui, viewModel)

        if (ui.sleepMenuVisible) {
            AlertDialog(
                onDismissRequest = viewModel::dismissSleepMenu,
                title = { Text(stringResource(Res.string.player_sleep_timer_title)) },
                text = {
                    Column {
                        SleepTimerOption.entries.forEach { option ->
                            val label = when (option) {
                                SleepTimerOption.Off -> stringResource(Res.string.player_sleep_timer_off)
                                SleepTimerOption.Min15 -> stringResource(Res.string.player_sleep_timer_15)
                                SleepTimerOption.Min30 -> stringResource(Res.string.player_sleep_timer_30)
                                SleepTimerOption.Min45 -> stringResource(Res.string.player_sleep_timer_45)
                                SleepTimerOption.Min60 -> stringResource(Res.string.player_sleep_timer_60)
                            }
                            Text(
                                text = label,
                                color = if (ui.sleepTimer == option) {
                                    StreamBoxColors.Teal
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { viewModel.setSleepTimer(option) }
                                    .padding(vertical = 12.dp),
                            )
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = viewModel::dismissSleepMenu) {
                        Text(stringResource(Res.string.cancel))
                    }
                },
            )
        }
    }
}

@Composable
private fun statusLabel(status: PlayerStatus): String = when (status) {
    PlayerStatus.LandscapeLocked -> stringResource(Res.string.player_landscape_locked)
    PlayerStatus.RotationUnlocked -> stringResource(Res.string.player_rotation_unlocked)
    PlayerStatus.SleepOff -> stringResource(Res.string.player_sleep_off)
    is PlayerStatus.SleepStarted -> stringResource(Res.string.player_sleep_started, status.minutes)
    PlayerStatus.SleepEnded -> stringResource(Res.string.player_sleep_ended)
    PlayerStatus.BackupsSaved -> "Backup URLs saved. Used on the next play or Retry."
    PlayerStatus.SubtitlesAdded -> stringResource(Res.string.player_subtitles_added)
    is PlayerStatus.SubtitlesFailed -> stringResource(Res.string.player_subtitles_failed)
}

/** Built like the sleep menu: Off, the tracks (selected in Teal), then add/remove for a local video. */
@Composable
private fun SubtitleMenu(ui: PlayerUiState, viewModel: PlayerViewModel) {
    var liveMenu by remember { mutableStateOf(false) }
    if (liveMenu) {
        LiveCaptionMenu(ui, viewModel) { liveMenu = false }
        return
    }
    AlertDialog(
        onDismissRequest = viewModel::dismissSubtitleMenu,
        title = { Text(stringResource(Res.string.player_subtitles)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                SubtitleMenuRow(stringResource(Res.string.player_subtitles_off), ui.selectedSubtitleId == null && !ui.liveCaptionState.active) {
                    viewModel.selectSubtitle(null)
                }
                if (LiveCaptionPlatform.isSupported) {
                    SubtitleMenuRow("Live captions", ui.liveCaptionState.active) { liveMenu = true }
                }
                ui.subtitleTracks.forEach { track ->
                    SubtitleMenuRow(subtitleTrackLabel(track), ui.selectedSubtitleId == track.id) {
                        viewModel.selectSubtitle(track.id)
                    }
                }
                if (ui.canAddSubtitles) {
                    SubtitleMenuRow(stringResource(Res.string.player_subtitles_add), false, viewModel::addSubtitleFile)
                }
                if (ui.localVideoId != null && ui.hasSubtitleFile) {
                    SubtitleMenuRow(stringResource(Res.string.player_subtitles_remove), false, viewModel::removeSubtitleFile)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = viewModel::dismissSubtitleMenu) {
                Text(stringResource(Res.string.cancel))
            }
        },
    )
}

@Composable
private fun subtitleTrackLabel(track: SubtitleTrack): String =
    if (track.isExternal) stringResource(Res.string.player_subtitles_file) else track.label

@Composable
private fun SubtitleMenuRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        text = label,
        color = if (selected) StreamBoxColors.Teal else MaterialTheme.colorScheme.onSurface,
        style = MaterialTheme.typography.bodyLarge,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
    )
}

@Composable
private fun CompatibilityButton(usingCompatibility: Boolean, onClick: () -> Unit) {
    TextButton(onClick = onClick) {
        Column {
            Text(if (usingCompatibility) "Use default player" else "Try compatibility mode", color = StreamBoxColors.Teal)
            if (usingCompatibility) Text("Powered by VideoLAN · LGPL 2.1+ · see About", style = MaterialTheme.typography.labelSmall, color = Color.White)
        }
    }
}
