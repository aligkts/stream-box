package com.alicious.streambox.presentation.screens.about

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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import com.alicious.streambox.config.AppConfig
import com.alicious.streambox.platform.platformAppVersion
import com.alicious.streambox.presentation.components.StreamBoxBackButton
import com.alicious.streambox.presentation.theme.StreamBoxColors
import com.alicious.streambox.resources.Res
import com.alicious.streambox.resources.about_body
import com.alicious.streambox.resources.about_opensource
import com.alicious.streambox.resources.about_opensource_list
import com.alicious.streambox.resources.about_title
import com.alicious.streambox.resources.app_name
import com.alicious.streambox.resources.content_disclaimer
import com.alicious.streambox.resources.privacy_open_web
import com.alicious.streambox.resources.settings_contact
import com.alicious.streambox.resources.settings_version
import com.alicious.streambox.resources.tagline
import org.jetbrains.compose.resources.stringResource

@Composable
fun AboutScreen(
    onBack: () -> Unit,
) {
    val uriHandler = LocalUriHandler.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(StreamBoxColors.Bg)
            .statusBarsPadding()
            .padding(horizontal = 20.dp),
    ) {
        StreamBoxBackButton(onClick = onBack)
        Text(
            text = stringResource(Res.string.about_title),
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
                text = stringResource(Res.string.app_name),
                style = MaterialTheme.typography.titleLarge,
                color = StreamBoxColors.Teal,
            )
            Text(
                text = stringResource(Res.string.tagline),
                style = MaterialTheme.typography.bodyMedium,
                color = StreamBoxColors.Sub,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "${stringResource(Res.string.settings_version)} ${platformAppVersion()}",
                style = MaterialTheme.typography.labelLarge,
                color = StreamBoxColors.Muted,
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = stringResource(Res.string.about_body),
                style = MaterialTheme.typography.bodyMedium,
                color = StreamBoxColors.Sub,
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = stringResource(Res.string.content_disclaimer),
                style = MaterialTheme.typography.bodySmall,
                color = StreamBoxColors.Muted,
            )
            Spacer(modifier = Modifier.height(24.dp))
            Text(
                text = stringResource(Res.string.about_opensource),
                style = MaterialTheme.typography.titleMedium,
                color = StreamBoxColors.Text,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(Res.string.about_opensource_list),
                style = MaterialTheme.typography.bodySmall,
                color = StreamBoxColors.Sub,
            )
            val notices = remember { bundledThirdPartyNotices() }
            if (notices.isNotEmpty()) {
                Spacer(modifier = Modifier.height(24.dp))
                Text(
                    text = "Third-party software",
                    style = MaterialTheme.typography.titleMedium,
                    color = StreamBoxColors.Text,
                )
                notices.forEach { ThirdPartyNoticeBlock(it) { url -> runCatching { uriHandler.openUri(url) } } }
            }
            Spacer(modifier = Modifier.height(24.dp))
            Text(
                text = "${stringResource(Res.string.settings_contact)}: ${AppConfig.SUPPORT_EMAIL}",
                style = MaterialTheme.typography.bodySmall,
                color = StreamBoxColors.Sub,
            )
            Spacer(modifier = Modifier.height(8.dp))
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

private const val SOURCE_REQUEST_URI =
    "mailto:alicious.apps@gmail.com?subject=VideoLAN%20playback%20library%203.7.3%20source"

@Composable
private fun ThirdPartyNoticeBlock(notice: ThirdPartyNotice, openUri: (String) -> Unit) {
    var showLicense by remember { mutableStateOf(false) }
    var showComponents by remember { mutableStateOf(false) }
    Spacer(modifier = Modifier.height(8.dp))
    Text(notice.title, style = MaterialTheme.typography.titleSmall, color = StreamBoxColors.Text)
    Text(notice.summary, style = MaterialTheme.typography.bodySmall, color = StreamBoxColors.Sub)
    TextButton(onClick = { showLicense = !showLicense }) {
        Text("View license (LGPL 2.1)", color = StreamBoxColors.Teal)
    }
    if (showLicense) {
        Text(notice.licenseText, style = MaterialTheme.typography.bodySmall, color = StreamBoxColors.Muted)
    }
    if (notice.componentsText != null) {
        TextButton(onClick = { showComponents = !showComponents }) {
            Text("Included components", color = StreamBoxColors.Teal)
        }
        if (showComponents) {
            Text(notice.componentsText, style = MaterialTheme.typography.bodySmall, color = StreamBoxColors.Muted)
        }
    }
    notice.sources.forEach { url ->
        TextButton(onClick = { openUri(url) }) { Text("Source code", color = StreamBoxColors.Teal) }
    }
    notice.offer?.let {
        Text(it, style = MaterialTheme.typography.bodySmall, color = StreamBoxColors.Sub)
    }
    TextButton(onClick = { openUri(SOURCE_REQUEST_URI) }) {
        Text("Request source by email", color = StreamBoxColors.Teal)
    }
}
