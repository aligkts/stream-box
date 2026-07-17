package com.alicious.streambox.presentation.screens.privacy

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import com.alicious.streambox.analytics.Analytics
import com.alicious.streambox.analytics.AnalyticsEvents
import com.alicious.streambox.config.AppConfig
import com.alicious.streambox.presentation.components.StreamBoxBackButton
import com.alicious.streambox.presentation.theme.StreamBoxColors
import com.alicious.streambox.resources.Res
import com.alicious.streambox.resources.privacy_body
import com.alicious.streambox.resources.privacy_open_web
import com.alicious.streambox.resources.privacy_title
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject

@Composable
fun PrivacyScreen(
    onBack: () -> Unit,
    analytics: Analytics = koinInject(),
) {
    val uriHandler = LocalUriHandler.current

    LaunchedEffect(Unit) {
        analytics.track(AnalyticsEvents.PRIVACY_OPENED)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(StreamBoxColors.Bg)
            .statusBarsPadding()
            .padding(horizontal = 20.dp),
    ) {
        StreamBoxBackButton(onClick = onBack)
        Text(
            text = stringResource(Res.string.privacy_title),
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
            Text(
                text = stringResource(Res.string.privacy_body),
                style = MaterialTheme.typography.bodyMedium,
                color = StreamBoxColors.Sub,
            )
            Spacer(modifier = Modifier.height(20.dp))
            TextButton(
                onClick = {
                    runCatching { uriHandler.openUri(AppConfig.PRIVACY_POLICY_URL) }
                },
            ) {
                Text(stringResource(Res.string.privacy_open_web), color = StreamBoxColors.Teal)
            }
            Spacer(modifier = Modifier.height(32.dp))
        }
    }
}
