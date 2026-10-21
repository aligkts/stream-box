package com.alicious.streambox.presentation.screens.addsource

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import com.alicious.streambox.platform.QrCodeScanner
import com.alicious.streambox.resources.scan_qr
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.alicious.streambox.presentation.components.SegmentedTabs
import com.alicious.streambox.presentation.components.StreamBoxBackButton
import com.alicious.streambox.presentation.components.StreamBoxPrimaryButton
import com.alicious.streambox.presentation.theme.StreamBoxColors
import com.alicious.streambox.resources.Res
import com.alicious.streambox.data.mediaserver.MediaServerError
import com.alicious.streambox.resources.add_source
import com.alicious.streambox.resources.add_source_media_server_tab
import com.alicious.streambox.resources.add_source_subtitle
import com.alicious.streambox.resources.connect_xtream
import com.alicious.streambox.resources.hide
import com.alicious.streambox.resources.import_playlist
import com.alicious.streambox.resources.m3u_url
import com.alicious.streambox.resources.media_library_account_rejected
import com.alicious.streambox.resources.media_server_error_credentials
import com.alicious.streambox.resources.media_server_error_failed
import com.alicious.streambox.resources.media_server_error_not_server
import com.alicious.streambox.resources.media_server_error_unreachable
import com.alicious.streambox.resources.media_server_http_warning
import com.alicious.streambox.resources.media_server_sign_in
import com.alicious.streambox.resources.media_server_url_hint
import com.alicious.streambox.resources.name_optional
import com.alicious.streambox.resources.password
import com.alicious.streambox.resources.server_url
import com.alicious.streambox.resources.show
import com.alicious.streambox.resources.tab_m3u
import com.alicious.streambox.resources.tab_xtream
import com.alicious.streambox.resources.user_agent_optional
import com.alicious.streambox.resources.username
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import androidx.compose.ui.platform.LocalClipboardManager
import org.koin.core.parameter.parametersOf

@Composable
fun AddSourceScreen(
    initialTab: AddSourceTab = AddSourceTab.M3U,
    onBack: () -> Unit,
    onImported: (playlistId: String) -> Unit,
    onMediaServerAdded: (playlistId: String) -> Unit,
    viewModel: AddSourceViewModel = koinViewModel { parametersOf(initialTab) },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val clipboard = LocalClipboardManager.current

    LaunchedEffect(state.successPlaylistId) {
        val id = state.successPlaylistId ?: return@LaunchedEffect
        viewModel.consumeSuccess()
        onImported(id)
    }
    LaunchedEffect(state.mediaServerAddedId) {
        val id = state.mediaServerAddedId ?: return@LaunchedEffect
        viewModel.consumeSuccess()
        onMediaServerAdded(id)
    }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = StreamBoxColors.Teal,
        unfocusedBorderColor = StreamBoxColors.Line2,
        focusedTextColor = StreamBoxColors.Text,
        unfocusedTextColor = StreamBoxColors.Text,
        cursorColor = StreamBoxColors.Teal,
        focusedLabelColor = StreamBoxColors.Muted,
        unfocusedLabelColor = StreamBoxColors.Muted,
        focusedContainerColor = StreamBoxColors.Surface2,
        unfocusedContainerColor = StreamBoxColors.Surface2,
    )

    val m3uLabel = stringResource(Res.string.tab_m3u)
    val xtreamLabel = stringResource(Res.string.tab_xtream)
    val mediaServerLabel = stringResource(Res.string.add_source_media_server_tab)
    val tabs = listOf(AddSourceTab.M3U, AddSourceTab.XTREAM, AddSourceTab.MEDIA_SERVER)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(StreamBoxColors.Bg)
            .statusBarsPadding()
            .padding(horizontal = 20.dp)
            .verticalScroll(rememberScrollState()),
    ) {
        StreamBoxBackButton(onClick = onBack)

        Text(
            text = stringResource(Res.string.add_source),
            style = MaterialTheme.typography.headlineMedium,
            color = StreamBoxColors.Text,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(Res.string.add_source_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = StreamBoxColors.Sub,
        )
        Spacer(modifier = Modifier.height(20.dp))

        SegmentedTabs(
            options = listOf(m3uLabel, xtreamLabel, mediaServerLabel),
            selectedIndex = tabs.indexOf(state.tab),
            onSelect = { index -> viewModel.onTabChange(tabs[index]) },
        )

        Spacer(modifier = Modifier.height(20.dp))
        // A media server is named after itself (its server name), so it has no name field.
        if (state.tab != AddSourceTab.MEDIA_SERVER) {
            OutlinedTextField(
                value = state.name,
                onValueChange = viewModel::onNameChange,
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(Res.string.name_optional)) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                colors = fieldColors,
            )
            Spacer(modifier = Modifier.height(12.dp))
        }

        when (state.tab) {
            AddSourceTab.M3U -> {
                TextButton(enabled = !state.isLoading, onClick = {
                    val text = try { clipboard.getText()?.text } catch (_: Exception) { null }
                    viewModel.onPasteM3u(text)
                }) { Text("Paste playlist link", color = StreamBoxColors.Teal) }
                OutlinedTextField(
                    value = state.m3uUrl,
                    onValueChange = viewModel::onM3uUrlChange,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(Res.string.m3u_url)) },
                    trailingIcon = QrCodeScanner.scan?.let { scan ->
                        {
                            IconButton(onClick = { scan(viewModel::onM3uUrlChange) }) {
                                Icon(
                                    imageVector = Icons.Filled.QrCodeScanner,
                                    contentDescription = stringResource(Res.string.scan_qr),
                                    tint = StreamBoxColors.Teal,
                                )
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors = fieldColors,
                )
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = state.userAgent,
                    onValueChange = viewModel::onUserAgentChange,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(Res.string.user_agent_optional)) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors = fieldColors,
                )
            }
            AddSourceTab.XTREAM -> {
                OutlinedTextField(
                    value = state.xtreamServer,
                    onValueChange = viewModel::onXtreamServerChange,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(Res.string.server_url)) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors = fieldColors,
                )
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = state.xtreamUsername,
                    onValueChange = viewModel::onXtreamUsernameChange,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(Res.string.username)) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors = fieldColors,
                )
                Spacer(modifier = Modifier.height(12.dp))
                PasswordField(
                    value = state.xtreamPassword,
                    onValueChange = viewModel::onXtreamPasswordChange,
                    visible = state.passwordVisible,
                    onToggleVisible = viewModel::togglePasswordVisible,
                    colors = fieldColors,
                )
            }
            AddSourceTab.MEDIA_SERVER -> {
                OutlinedTextField(
                    value = state.mediaServerUrl,
                    onValueChange = viewModel::onMediaServerUrlChange,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(Res.string.media_server_url_hint)) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors = fieldColors,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
                if (state.showHttpWarning) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = stringResource(Res.string.media_server_http_warning),
                        color = StreamBoxColors.Sub,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = state.mediaServerUsername,
                    onValueChange = viewModel::onMediaServerUsernameChange,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(Res.string.username)) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors = fieldColors,
                )
                Spacer(modifier = Modifier.height(12.dp))
                PasswordField(
                    value = state.mediaServerPassword,
                    onValueChange = viewModel::onMediaServerPasswordChange,
                    visible = state.passwordVisible,
                    onToggleVisible = viewModel::togglePasswordVisible,
                    colors = fieldColors,
                )
            }
        }

        val errorText = state.mediaServerError?.let { mediaServerErrorText(it) } ?: state.errorMessage
        if (errorText != null) {
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = errorText,
                color = StreamBoxColors.Red,
                style = MaterialTheme.typography.bodySmall,
            )
        }

        Spacer(modifier = Modifier.height(24.dp))
        if (state.isLoading) {
            CircularProgressIndicator(
                modifier = Modifier.align(Alignment.CenterHorizontally),
                color = StreamBoxColors.Teal,
            )
        } else {
            StreamBoxPrimaryButton(
                text = when (state.tab) {
                    AddSourceTab.M3U -> stringResource(Res.string.import_playlist)
                    AddSourceTab.XTREAM -> stringResource(Res.string.connect_xtream)
                    AddSourceTab.MEDIA_SERVER -> stringResource(Res.string.media_server_sign_in)
                },
                onClick = viewModel::import,
                enabled = state.canSubmit,
            )
        }
        Spacer(modifier = Modifier.height(32.dp))
    }
}

@Composable
private fun PasswordField(
    value: String,
    onValueChange: (String) -> Unit,
    visible: Boolean,
    onToggleVisible: () -> Unit,
    colors: TextFieldColors,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(stringResource(Res.string.password)) },
        singleLine = true,
        shape = RoundedCornerShape(12.dp),
        colors = colors,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        trailingIcon = {
            TextButton(onClick = onToggleVisible) {
                Text(if (visible) stringResource(Res.string.hide) else stringResource(Res.string.show))
            }
        },
    )
}

/** The fixed text for a media-server failure; shared with the Library screen. */
@Composable
internal fun mediaServerErrorText(error: MediaServerError): String = stringResource(mediaServerErrorRes(error))

internal fun mediaServerErrorRes(error: MediaServerError): StringResource = when (error) {
    MediaServerError.WRONG_CREDENTIALS -> Res.string.media_server_error_credentials
    MediaServerError.NOT_A_SERVER -> Res.string.media_server_error_not_server
    MediaServerError.UNREACHABLE -> Res.string.media_server_error_unreachable
    MediaServerError.ACCOUNT_REJECTED -> Res.string.media_library_account_rejected
    MediaServerError.SIGN_IN_AGAIN, MediaServerError.FAILED -> Res.string.media_server_error_failed
}
