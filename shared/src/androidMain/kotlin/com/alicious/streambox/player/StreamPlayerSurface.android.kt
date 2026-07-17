package com.alicious.streambox.player

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView

@Composable
actual fun StreamPlayerSurface(
    player: StreamPlayer,
    modifier: Modifier,
) {
    val exo = (player as? AndroidStreamPlayer)?.exoPlayer ?: return

    AndroidView(
        modifier = modifier,
        factory = { context ->
            PlayerView(context).apply {
                useController = false
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                this.player = exo
            }
        },
        update = { view ->
            view.player = exo
        },
    )
}
