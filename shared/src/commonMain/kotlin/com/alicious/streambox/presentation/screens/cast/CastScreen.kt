package com.alicious.streambox.presentation.screens.cast

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.CastConnected
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.alicious.streambox.dlna.CastQuota
import com.alicious.streambox.presentation.theme.StreamBoxColors
import com.alicious.streambox.resources.Res
import com.alicious.streambox.resources.cast_apps_body
import com.alicious.streambox.resources.cast_apps_mirror_body
import com.alicious.streambox.resources.guide_dlna
import com.alicious.streambox.resources.guide_mirror
import com.alicious.streambox.resources.guide_protected
import com.alicious.streambox.resources.guides_title
import com.alicious.streambox.resources.mirror_active_title
import com.alicious.streambox.resources.mirror_blocked_title
import com.alicious.streambox.resources.mirror_failed_title
import com.alicious.streambox.resources.mirror_idle_title
import com.alicious.streambox.resources.mirror_no_picture_title
import com.alicious.streambox.resources.mirror_paused_title
import com.alicious.streambox.resources.mirror_privacy_note
import com.alicious.streambox.resources.mirror_protected_note
import com.alicious.streambox.resources.mirror_stop
import com.alicious.streambox.resources.mirror_title
import com.alicious.streambox.resources.mirror_waiting_title
import com.alicious.streambox.resources.cast_apps_title
import com.alicious.streambox.resources.cast_failed_body
import com.alicious.streambox.resources.cast_failed_title
import com.alicious.streambox.resources.cast_free_left
import com.alicious.streambox.resources.cast_no_car_body
import com.alicious.streambox.resources.cast_no_car_title
import com.alicious.streambox.resources.cast_quota_body
import com.alicious.streambox.resources.cast_quota_title
import com.alicious.streambox.resources.cast_ready_body
import com.alicious.streambox.resources.cast_ready_title
import com.alicious.streambox.resources.cast_receiving_title
import com.alicious.streambox.resources.cast_starting
import com.alicious.streambox.resources.cast_step_1
import com.alicious.streambox.resources.cast_step_2
import com.alicious.streambox.resources.cast_step_3
import com.alicious.streambox.resources.cast_steps_title
import com.alicious.streambox.resources.cast_network_note
import com.alicious.streambox.resources.nav_cast
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun CastScreen(viewModel: CastViewModel = koinViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val carConnected by viewModel.carConnected.collectAsStateWithLifecycle()
    val mirrorPhase by viewModel.mirrorPhase.collectAsStateWithLifecycle()

    // Receive only while a car is connected and this screen is up.
    DisposableEffect(carConnected) {
        if (carConnected) viewModel.startReceiver()
        onDispose { viewModel.stopReceiver() }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp),
    ) {
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = stringResource(Res.string.nav_cast),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
            color = StreamBoxColors.Text,
        )
        Spacer(modifier = Modifier.height(16.dp))
        StatusCard(state)
        state.freeCastsLeft?.let { left ->
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(Res.string.cast_free_left, left, CastQuota.FREE_CASTS),
                style = MaterialTheme.typography.bodySmall,
                color = StreamBoxColors.Muted,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }

        Spacer(modifier = Modifier.height(24.dp))
        SectionTitle(stringResource(Res.string.cast_steps_title))
        Step(1, stringResource(Res.string.cast_step_1))
        Step(2, stringResource(Res.string.cast_step_2))
        Step(3, stringResource(Res.string.cast_step_3))

        Spacer(modifier = Modifier.height(20.dp))
        SectionTitle(stringResource(Res.string.cast_apps_title))
        Body(stringResource(Res.string.cast_apps_body))
        // Screen mirroring exists only where the section below is shown (iOS).
        if (viewModel.mirrorSupported) Body(stringResource(Res.string.cast_apps_mirror_body))
        Spacer(modifier = Modifier.height(10.dp))
        Body(stringResource(Res.string.cast_network_note))
        if (viewModel.mirrorSupported) {
            MirrorSection(mirrorPhase, onStop = viewModel::stopMirroring)
        }
        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
private fun MirrorSection(phase: ScreenMirrorPhase, onStop: () -> Unit) {
    Spacer(modifier = Modifier.height(24.dp))
    SectionTitle(stringResource(Res.string.mirror_title))
    val title = when (phase) {
        ScreenMirrorPhase.UNAVAILABLE -> stringResource(Res.string.mirror_title)
        ScreenMirrorPhase.IDLE -> stringResource(Res.string.mirror_idle_title)
        ScreenMirrorPhase.WAITING -> stringResource(Res.string.mirror_waiting_title)
        ScreenMirrorPhase.NO_PICTURE -> stringResource(Res.string.mirror_no_picture_title)
        ScreenMirrorPhase.MIRRORING -> stringResource(Res.string.mirror_active_title)
        ScreenMirrorPhase.BLOCKED -> stringResource(Res.string.mirror_blocked_title)
        ScreenMirrorPhase.PAUSED -> stringResource(Res.string.mirror_paused_title)
        ScreenMirrorPhase.FAILED -> stringResource(Res.string.mirror_failed_title)
    }
    val icon = when (phase) {
        ScreenMirrorPhase.UNAVAILABLE -> Icons.Filled.DirectionsCar
        ScreenMirrorPhase.FAILED -> Icons.Filled.ErrorOutline
        ScreenMirrorPhase.MIRRORING, ScreenMirrorPhase.BLOCKED -> Icons.Filled.CastConnected
        else -> Icons.Filled.Cast
    }
    StatusRow(
        icon = icon,
        title = title,
        body = mirrorPhaseBody(phase)?.let { stringResource(it) },
        active = phase == ScreenMirrorPhase.MIRRORING,
    )
    if (phase == ScreenMirrorPhase.IDLE || phase == ScreenMirrorPhase.WAITING) {
        Spacer(modifier = Modifier.height(10.dp))
        ScreenBroadcastButton()
    }
    when (phase) {
        ScreenMirrorPhase.WAITING, ScreenMirrorPhase.NO_PICTURE, ScreenMirrorPhase.MIRRORING,
        ScreenMirrorPhase.BLOCKED, ScreenMirrorPhase.PAUSED -> TextButton(onClick = onStop) {
            Text(stringResource(Res.string.mirror_stop), color = StreamBoxColors.Teal)
        }
        else -> Unit
    }
    Spacer(modifier = Modifier.height(10.dp))
    Body(stringResource(Res.string.mirror_privacy_note))
    Spacer(modifier = Modifier.height(6.dp))
    Body(stringResource(Res.string.mirror_protected_note))

    Spacer(modifier = Modifier.height(20.dp))
    SectionTitle(stringResource(Res.string.guides_title))
    senderAppGuides.forEach { guide ->
        val method = when (guide.method) {
            GuideMethod.MIRROR -> stringResource(Res.string.guide_mirror)
            GuideMethod.DLNA_CAST -> stringResource(Res.string.guide_dlna)
            GuideMethod.PROTECTED -> stringResource(Res.string.guide_protected)
        }
        Row(
            modifier = Modifier.padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = guide.app,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                color = StreamBoxColors.Text,
            )
            Text(
                text = method,
                style = MaterialTheme.typography.bodyMedium,
                color = StreamBoxColors.Sub,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun StatusCard(state: CastUiState) {
    val (icon, title, body) = when (state.phase) {
        CastPhase.NO_CAR -> Triple(
            Icons.Filled.DirectionsCar,
            stringResource(Res.string.cast_no_car_title),
            stringResource(Res.string.cast_no_car_body),
        )
        CastPhase.STARTING -> Triple(Icons.Filled.Cast, stringResource(Res.string.cast_starting), null)
        CastPhase.READY -> Triple(
            Icons.Filled.Cast,
            stringResource(Res.string.cast_ready_title),
            stringResource(Res.string.cast_ready_body),
        )
        CastPhase.RECEIVING -> Triple(
            Icons.Filled.CastConnected,
            stringResource(Res.string.cast_receiving_title),
            state.title,
        )
        CastPhase.QUOTA_EXCEEDED -> Triple(
            Icons.Filled.ErrorOutline,
            stringResource(Res.string.cast_quota_title),
            stringResource(Res.string.cast_quota_body, CastQuota.FREE_CASTS),
        )
        CastPhase.FAILED -> Triple(
            Icons.Filled.ErrorOutline,
            stringResource(Res.string.cast_failed_title),
            stringResource(Res.string.cast_failed_body),
        )
    }
    val active = state.phase == CastPhase.READY || state.phase == CastPhase.RECEIVING
    StatusRow(icon = icon, title = title, body = body, active = active)
}

@Composable
private fun StatusRow(icon: ImageVector, title: String, body: String?, active: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(StreamBoxColors.Surface2)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (active) StreamBoxColors.Teal else StreamBoxColors.Muted,
            modifier = Modifier.size(32.dp),
        )
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = StreamBoxColors.Text,
            )
            body?.let {
                Spacer(modifier = Modifier.height(2.dp))
                Text(text = it, style = MaterialTheme.typography.bodyMedium, color = StreamBoxColors.Sub)
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = StreamBoxColors.Muted,
        modifier = Modifier.padding(bottom = 10.dp),
    )
}

@Composable
private fun Step(number: Int, text: String) {
    Row(
        modifier = Modifier.padding(bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            modifier = Modifier
                .size(24.dp)
                .clip(CircleShape)
                .background(StreamBoxColors.Teal),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = number.toString(),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = StreamBoxColors.Bg,
            )
        }
        Text(text = text, style = MaterialTheme.typography.bodyMedium, color = StreamBoxColors.Text)
    }
}

@Composable
private fun Body(text: String) {
    Text(text = text, style = MaterialTheme.typography.bodyMedium, color = StreamBoxColors.Sub)
}
