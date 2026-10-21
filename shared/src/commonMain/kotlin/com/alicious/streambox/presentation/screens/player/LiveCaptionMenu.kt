package com.alicious.streambox.presentation.screens.player

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import com.alicious.streambox.player.LiveCaptionPlatform
import com.alicious.streambox.player.LiveCaptionStatus

@Composable
internal fun LiveCaptionMenu(ui: PlayerUiState, viewModel: PlayerViewModel, onBack: () -> Unit) {
    val locales = LiveCaptionPlatform.supportedLocales
    var locale by remember { mutableStateOf(ui.liveCaptionState.locale.takeIf { it in locales } ?: locales.firstOrNull() ?: "en-US") }
    val active = ui.liveCaptionState.active
    AlertDialog(
        onDismissRequest = onBack,
        title = { Text("Live captions") },
        text = {
            Column {
                Text("Recognize the video's speech on this device. Captions aren't translated or saved.")
                locales.forEach { value ->
                    TextButton(onClick = { viewModel.stopLiveCaptions(); locale = value }) {
                        Text((if (locale == value) "✓ " else "") + if (value == "tr-TR") "Turkish" else "English")
                    }
                }
                Text(when {
                    locales.isEmpty() -> "On-device speech recognition isn't available for English or Turkish on this device."
                    !ui.canStartLiveCaptions && !active -> "Live captions aren't available for this video. Play a supported local video to start."
                    else -> when (ui.liveCaptionState.status) {
                        LiveCaptionStatus.Off -> "Live captions are off."
                        LiveCaptionStatus.Starting -> "Starting on-device recognition…"
                        LiveCaptionStatus.Running -> "Listening to the video's audio."
                        LiveCaptionStatus.PermissionDenied -> "Allow Speech Recognition in Settings to use live captions."
                        LiveCaptionStatus.ModelUnavailable -> "On-device speech recognition isn't available for this language."
                        LiveCaptionStatus.PremiumRequired -> "Live captions require StreamBox Pro."
                        LiveCaptionStatus.Unavailable -> "Live captions aren't available for this video."
                    }
                })
                Text("Available for supported local videos. HLS and the compatibility player aren't supported.")
            }
        },
        confirmButton = {
            TextButton(
                onClick = { if (active) viewModel.stopLiveCaptions() else viewModel.startLiveCaptions(locale) },
                enabled = active || (ui.canStartLiveCaptions && locale in locales),
            ) { Text(if (active) "Stop" else "Start") }
        },
        dismissButton = { TextButton(onClick = onBack) { Text("Back") } },
    )
}
