package com.alicious.streambox.presentation.screens.cast

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** The system broadcast picker button that starts iPhone screen mirroring. Android shows nothing. */
@Composable
expect fun ScreenBroadcastButton(modifier: Modifier = Modifier)
