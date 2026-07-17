package com.alicious.streambox.player

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

@Composable
expect fun StreamPlayerSurface(
    player: StreamPlayer,
    modifier: Modifier = Modifier,
)
