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
                // Embedded subtitles follow the user's Android caption settings (style and size).
                subtitleView?.apply {
                    setUserDefaultStyle()
                    setUserDefaultTextSize()
                }
            }
        },
        update = { view ->
            view.player = exo
        },
        // Detach so a disposed view does not keep the shared player's video output and listeners.
        onRelease = { it.player = null },
    )
}
