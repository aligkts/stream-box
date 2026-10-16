package com.alicious.streambox.presentation.screens.player

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp

@Composable
internal fun BackupStreamDialog(ui: PlayerUiState, viewModel: PlayerViewModel) {
    AlertDialog(
        onDismissRequest = viewModel::dismissBackups,
        title = { Text("Backup stream URLs") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("If this channel fails, StreamBox tries these addresses in order. Add up to 5 HTTP or HTTPS URLs, one per line. Leave empty to remove them. Changes apply on the next play or Retry.")
                OutlinedTextField(
                    value = ui.backupText,
                    onValueChange = viewModel::editBackups,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 220.dp),
                    enabled = !ui.backupSaving,
                    label = { Text("URLs") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    isError = ui.backupError != null,
                )
                ui.backupError?.let { Text(it) }
            }
        },
        confirmButton = {
            TextButton(onClick = viewModel::saveBackups, enabled = !ui.backupSaving) {
                Text(if (ui.backupSaving) "Saving…" else "Save")
            }
        },
        dismissButton = {
            TextButton(onClick = viewModel::dismissBackups, enabled = !ui.backupSaving) { Text("Cancel") }
        },
    )
}
