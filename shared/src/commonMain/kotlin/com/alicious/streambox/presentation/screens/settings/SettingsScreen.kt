package com.alicious.streambox.presentation.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.alicious.streambox.config.AppConfig
import com.alicious.streambox.presentation.theme.StreamBoxColors
import com.alicious.streambox.resources.Res
import com.alicious.streambox.resources.cancel
import com.alicious.streambox.resources.content_disclaimer
import com.alicious.streambox.resources.save
import com.alicious.streambox.resources.settings_about
import com.alicious.streambox.resources.settings_auto_pip
import com.alicious.streambox.resources.settings_hide_unavailable
import com.alicious.streambox.resources.settings_hide_unavailable_body
import com.alicious.streambox.resources.settings_cache_cleared
import com.alicious.streambox.resources.settings_clear_cache
import com.alicious.streambox.resources.settings_clear_cache_confirm_body
import com.alicious.streambox.resources.settings_clear_cache_confirm_title
import com.alicious.streambox.resources.settings_contact
import com.alicious.streambox.resources.settings_contact_subject
import com.alicious.streambox.resources.settings_car_setup
import com.alicious.streambox.resources.settings_privacy
import com.alicious.streambox.resources.settings_refresh
import com.alicious.streambox.resources.settings_refresh_empty
import com.alicious.streambox.resources.settings_refresh_failed
import com.alicious.streambox.resources.settings_refresh_ok
import com.alicious.streambox.resources.settings_section_data
import com.alicious.streambox.resources.settings_section_playback
import com.alicious.streambox.resources.settings_section_support
import com.alicious.streambox.resources.settings_title
import com.alicious.streambox.resources.settings_ua_cleared
import com.alicious.streambox.resources.settings_ua_clear
import com.alicious.streambox.resources.settings_ua_default
import com.alicious.streambox.resources.settings_ua_dialog_title
import com.alicious.streambox.resources.settings_ua_saved
import com.alicious.streambox.resources.settings_ua_title
import com.alicious.streambox.resources.settings_version
import io.ktor.http.encodeURLParameter
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun SettingsScreen(
    onOpenPrivacy: () -> Unit,
    onOpenAbout: () -> Unit,
    onOpenCarSetup: (() -> Unit)? = null,
    viewModel: SettingsViewModel = koinViewModel(),
) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val uriHandler = LocalUriHandler.current
    val contactSubject = stringResource(Res.string.settings_contact_subject)
    val uaPreview = ui.defaultUserAgent.ifBlank { stringResource(Res.string.settings_ua_default) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(StreamBoxColors.Bg)
            .statusBarsPadding(),
    ) {
        Text(
            text = stringResource(Res.string.settings_title),
            style = MaterialTheme.typography.headlineMedium,
            color = StreamBoxColors.Text,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
        ) {
            ui.status?.let { status ->
                SettingsStatusPill(text = statusLabel(status))
                Spacer(modifier = Modifier.height(12.dp))
            }

            if (onOpenCarSetup != null) {
                SettingsGroup {
                    SettingsNavRow(
                        title = stringResource(Res.string.settings_car_setup),
                        onClick = onOpenCarSetup,
                    )
                }
                Spacer(modifier = Modifier.height(16.dp))
            }

            SettingsSectionLabel(stringResource(Res.string.settings_section_playback))
            Spacer(modifier = Modifier.height(8.dp))
            SettingsGroup {
                SettingsNavRow(
                    title = stringResource(Res.string.settings_ua_title),
                    value = uaPreview,
                    onClick = viewModel::openUserAgentDialog,
                )
                SettingsDivider()
                SettingsSwitchRow(
                    title = stringResource(Res.string.settings_auto_pip),
                    checked = ui.autoPip,
                    onCheckedChange = viewModel::setAutoPip,
                )
            }

            Spacer(modifier = Modifier.height(20.dp))
            SettingsSectionLabel(stringResource(Res.string.settings_section_data))
            Spacer(modifier = Modifier.height(8.dp))
            SettingsGroup {
                SettingsSwitchRow(
                    title = "Refresh playlists on app open",
                    body = "Off by default. When enabled, updates saved playlists once on the next app launch, after playback stops.",
                    checked = ui.refreshOnOpen,
                    onCheckedChange = viewModel::setRefreshOnOpen,
                )
                SettingsDivider()
                SettingsNavRow(
                    title = stringResource(Res.string.settings_refresh),
                    trailing = if (ui.isRefreshing) {
                        {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                color = StreamBoxColors.Teal,
                                strokeWidth = 2.dp,
                            )
                        }
                    } else {
                        null
                    },
                    onClick = if (ui.isRefreshing) null else viewModel::refreshPlaylists,
                )
                SettingsDivider()
                SettingsSwitchRow(
                    title = stringResource(Res.string.settings_hide_unavailable),
                    body = stringResource(Res.string.settings_hide_unavailable_body),
                    checked = ui.hideUnavailable,
                    onCheckedChange = viewModel::setHideUnavailable,
                )
                SettingsDivider()
                SettingsNavRow(
                    title = stringResource(Res.string.settings_clear_cache),
                    onClick = if (ui.isClearingCache) null else viewModel::openClearCacheConfirm,
                    trailing = if (ui.isClearingCache) {
                        {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                color = StreamBoxColors.Teal,
                                strokeWidth = 2.dp,
                            )
                        }
                    } else {
                        null
                    },
                )
            }

            Spacer(modifier = Modifier.height(20.dp))
            SettingsSectionLabel(stringResource(Res.string.settings_section_support))
            Spacer(modifier = Modifier.height(8.dp))
            SettingsGroup {
                SettingsNavRow(
                    title = stringResource(Res.string.settings_privacy),
                    onClick = onOpenPrivacy,
                )
                SettingsDivider()
                SettingsNavRow(
                    title = stringResource(Res.string.settings_contact),
                    value = AppConfig.SUPPORT_EMAIL,
                    onClick = {
                        val mailto =
                            "mailto:${AppConfig.SUPPORT_EMAIL}?subject=${contactSubject.encodeURLParameter()}"
                        runCatching { uriHandler.openUri(mailto) }
                    },
                )
                SettingsDivider()
                SettingsNavRow(
                    title = stringResource(Res.string.settings_about),
                    onClick = onOpenAbout,
                )
                SettingsDivider()
                SettingsValueRow(
                    title = stringResource(Res.string.settings_version),
                    value = ui.version,
                )
            }

            Spacer(modifier = Modifier.height(24.dp))
            Text(
                text = stringResource(Res.string.content_disclaimer),
                style = MaterialTheme.typography.labelSmall,
                color = StreamBoxColors.Muted,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            Spacer(modifier = Modifier.height(24.dp))
        }
    }

    if (ui.userAgentDialogVisible) {
        AlertDialog(
            onDismissRequest = viewModel::dismissUserAgentDialog,
            title = {
                Text(
                    stringResource(Res.string.settings_ua_dialog_title),
                    color = StreamBoxColors.Text,
                )
            },
            text = {
                OutlinedTextField(
                    value = ui.userAgentDraft,
                    onValueChange = viewModel::onUserAgentDraftChange,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = false,
                    maxLines = 3,
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = StreamBoxColors.Teal,
                        unfocusedBorderColor = StreamBoxColors.Line2,
                        focusedTextColor = StreamBoxColors.Text,
                        unfocusedTextColor = StreamBoxColors.Text,
                        cursorColor = StreamBoxColors.Teal,
                    ),
                )
            },
            confirmButton = {
                TextButton(onClick = viewModel::saveUserAgent) {
                    Text(stringResource(Res.string.save), color = StreamBoxColors.Teal)
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = viewModel::clearUserAgent) {
                        Text(stringResource(Res.string.settings_ua_clear), color = StreamBoxColors.Muted)
                    }
                    TextButton(onClick = viewModel::dismissUserAgentDialog) {
                        Text(stringResource(Res.string.cancel), color = StreamBoxColors.Sub)
                    }
                }
            },
            containerColor = StreamBoxColors.Surface,
        )
    }

    if (ui.clearCacheConfirmVisible) {
        AlertDialog(
            onDismissRequest = viewModel::dismissClearCacheConfirm,
            title = {
                Text(
                    stringResource(Res.string.settings_clear_cache_confirm_title),
                    color = StreamBoxColors.Text,
                )
            },
            text = {
                Text(
                    stringResource(Res.string.settings_clear_cache_confirm_body),
                    color = StreamBoxColors.Sub,
                )
            },
            confirmButton = {
                TextButton(onClick = viewModel::clearCache) {
                    Text(stringResource(Res.string.settings_clear_cache), color = StreamBoxColors.Teal)
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissClearCacheConfirm) {
                    Text(stringResource(Res.string.cancel), color = StreamBoxColors.Sub)
                }
            },
            containerColor = StreamBoxColors.Surface,
        )
    }
}

@Composable
private fun SettingsSectionLabel(text: String) {
    Text(
        text = text.uppercase(),
        style = MaterialTheme.typography.labelMedium,
        color = StreamBoxColors.Muted,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(start = 4.dp),
    )
}

@Composable
private fun SettingsGroup(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(StreamBoxColors.Surface),
    ) {
        content()
    }
}

@Composable
private fun SettingsDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(start = 16.dp),
        thickness = 1.dp,
        color = StreamBoxColors.Line,
    )
}

@Composable
private fun SettingsStatusPill(text: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(StreamBoxColors.TealDim)
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            color = StreamBoxColors.Teal,
        )
    }
}

@Composable
private fun SettingsNavRow(
    title: String,
    value: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)?,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier,
            )
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = StreamBoxColors.Text,
            )
            if (value != null) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodySmall,
                    color = StreamBoxColors.Sub,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (trailing != null) {
            trailing()
        } else if (onClick != null) {
            IconChevron()
        }
    }
}

@Composable
private fun SettingsValueRow(
    title: String,
    value: String,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = StreamBoxColors.Text,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = StreamBoxColors.Muted,
        )
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    body: String? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = StreamBoxColors.Text,
            )
            body?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = StreamBoxColors.Muted,
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = StreamBoxColors.Bg,
                checkedTrackColor = StreamBoxColors.Teal,
                uncheckedThumbColor = StreamBoxColors.Text,
                uncheckedTrackColor = StreamBoxColors.Surface4,
                uncheckedBorderColor = StreamBoxColors.Line2,
            ),
        )
    }
}

@Composable
private fun IconChevron() {
    Icon(
        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
        contentDescription = null,
        tint = StreamBoxColors.Muted,
        modifier = Modifier.size(22.dp),
    )
}

@Composable
private fun statusLabel(status: SettingsStatus): String = when (status) {
    SettingsStatus.UserAgentSaved -> stringResource(Res.string.settings_ua_saved)
    SettingsStatus.UserAgentCleared -> stringResource(Res.string.settings_ua_cleared)
    SettingsStatus.CacheCleared -> stringResource(Res.string.settings_cache_cleared)
    SettingsStatus.RefreshError -> "Couldn’t refresh playlists. Saved channels are still available."
    SettingsStatus.RefreshBusy -> "Playlists are already being refreshed."
    SettingsStatus.RefreshEmpty -> stringResource(Res.string.settings_refresh_empty)
    is SettingsStatus.RefreshOk -> stringResource(Res.string.settings_refresh_ok, status.count)
    is SettingsStatus.RefreshFailed ->
        stringResource(Res.string.settings_refresh_failed, status.playlistName)
}
