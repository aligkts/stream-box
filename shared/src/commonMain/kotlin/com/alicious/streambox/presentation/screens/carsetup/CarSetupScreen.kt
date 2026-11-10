package com.alicious.streambox.presentation.screens.carsetup

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.alicious.streambox.domain.carsetup.PermissionRow
import com.alicious.streambox.presentation.components.StreamBoxBackButton
import com.alicious.streambox.presentation.components.StreamBoxPrimaryButton
import com.alicious.streambox.presentation.theme.StreamBoxColors
import com.alicious.streambox.resources.Res
import com.alicious.streambox.resources.car_setup_allow
import com.alicious.streambox.resources.car_setup_allowed
import com.alicious.streambox.resources.car_setup_asked
import com.alicious.streambox.resources.car_setup_cast_body
import com.alicious.streambox.resources.car_setup_cast_title
import com.alicious.streambox.resources.car_setup_done
import com.alicious.streambox.resources.car_setup_location_body
import com.alicious.streambox.resources.car_setup_location_title
import com.alicious.streambox.resources.car_setup_mirror_body
import com.alicious.streambox.resources.car_setup_mirror_title
import com.alicious.streambox.resources.car_setup_network_body
import com.alicious.streambox.resources.car_setup_network_title
import com.alicious.streambox.resources.car_setup_open_settings
import com.alicious.streambox.resources.car_setup_title
import com.alicious.streambox.resources.car_setup_videos_body
import com.alicious.streambox.resources.car_setup_videos_title
import com.alicious.streambox.resources.car_setup_watch_body
import com.alicious.streambox.resources.car_setup_watch_title
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun CarSetupScreen(
    onClose: () -> Unit,
    viewModel: CarSetupViewModel = koinViewModel(),
) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    // Every way out (Done, back button, back gesture) removes the screen, so this records it exactly once.
    DisposableEffect(viewModel) {
        onDispose { viewModel.dismiss() }
    }
    val close = onClose

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(StreamBoxColors.Bg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp),
    ) {
        StreamBoxBackButton(onClick = close)
        Text(
            text = stringResource(Res.string.car_setup_title),
            style = MaterialTheme.typography.headlineMedium,
            color = StreamBoxColors.Text,
        )
        Spacer(modifier = Modifier.height(12.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState()),
        ) {
            Feature(Res.string.car_setup_watch_title, Res.string.car_setup_watch_body)
            Feature(Res.string.car_setup_cast_title, Res.string.car_setup_cast_body)
            Feature(Res.string.car_setup_mirror_title, Res.string.car_setup_mirror_body)
            Feature(Res.string.car_setup_videos_title, Res.string.car_setup_videos_body)
            Spacer(modifier = Modifier.height(8.dp))
            Permission(
                title = Res.string.car_setup_location_title,
                body = Res.string.car_setup_location_body,
                row = ui.location,
                onAllow = viewModel::allowLocation,
                onOpenSettings = viewModel::openSettings,
            )
            Permission(
                title = Res.string.car_setup_network_title,
                body = Res.string.car_setup_network_body,
                row = ui.localNetwork,
                onAllow = viewModel::allowLocalNetwork,
                onOpenSettings = viewModel::openSettings,
            )
        }
        Spacer(modifier = Modifier.height(12.dp))
        StreamBoxPrimaryButton(text = stringResource(Res.string.car_setup_done), onClick = close)
        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
private fun Feature(title: StringResource, body: StringResource) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
        Text(
            text = stringResource(title),
            style = MaterialTheme.typography.titleMedium,
            color = StreamBoxColors.Teal,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = stringResource(body),
            style = MaterialTheme.typography.bodyMedium,
            color = StreamBoxColors.Sub,
        )
    }
}

@Composable
private fun Permission(
    title: StringResource,
    body: StringResource,
    row: PermissionRow,
    onAllow: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(title),
                style = MaterialTheme.typography.titleMedium,
                color = StreamBoxColors.Text,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = stringResource(body),
                style = MaterialTheme.typography.bodySmall,
                color = StreamBoxColors.Sub,
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        when (row) {
            PermissionRow.ALLOW -> TextButton(onClick = onAllow) {
                Text(stringResource(Res.string.car_setup_allow), color = StreamBoxColors.Teal)
            }
            PermissionRow.OPEN_SETTINGS -> TextButton(onClick = onOpenSettings) {
                Text(stringResource(Res.string.car_setup_open_settings), color = StreamBoxColors.Teal)
            }
            PermissionRow.GRANTED -> Text(
                text = "✓ " + stringResource(Res.string.car_setup_allowed),
                style = MaterialTheme.typography.labelLarge,
                color = StreamBoxColors.Teal,
            )
            PermissionRow.ASKED -> Text(
                text = stringResource(Res.string.car_setup_asked),
                style = MaterialTheme.typography.labelLarge,
                color = StreamBoxColors.Muted,
            )
        }
    }
}
