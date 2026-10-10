package com.alicious.streambox.player

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * System route picker for sending playback to an AirPlay target.
 * iOS: AVRoutePickerView. Android: renders nothing.
 */
@Composable
expect fun AirPlayButton(modifier: Modifier = Modifier)
