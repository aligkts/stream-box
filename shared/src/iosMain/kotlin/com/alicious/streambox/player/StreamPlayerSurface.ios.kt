package com.alicious.streambox.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.UIKitInteropProperties
import androidx.compose.ui.viewinterop.UIKitView
import kotlinx.cinterop.CValue
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.readValue
import platform.AVFoundation.AVLayerVideoGravityResizeAspect
import platform.AVFoundation.AVPlayerLayer
import platform.CoreGraphics.CGPoint
import platform.CoreGraphics.CGRectZero
import platform.UIKit.UIColor
import platform.UIKit.UIEvent
import platform.UIKit.UIView

@OptIn(ExperimentalForeignApi::class)
private class PlayerHostView(
    private val playerLayer: AVPlayerLayer,
) : UIView(CGRectZero.readValue()) {
    init {
        userInteractionEnabled = false
        backgroundColor = UIColor.blackColor
        layer.addSublayer(playerLayer)
    }

    override fun layoutSubviews() {
        super.layoutSubviews()
        playerLayer.frame = bounds
    }

    // Never claim touches — Compose overlays (controls) must receive them.
    override fun hitTest(point: CValue<CGPoint>, withEvent: UIEvent?): UIView? = null
}

@OptIn(ExperimentalForeignApi::class)
@Composable
actual fun StreamPlayerSurface(
    player: StreamPlayer,
    modifier: Modifier,
) {
    val iosPlayer = player as? IosStreamPlayer ?: return
    val avPlayer = iosPlayer.avPlayer

    val playerLayer = remember(avPlayer) {
        AVPlayerLayer.playerLayerWithPlayer(avPlayer).apply {
            videoGravity = AVLayerVideoGravityResizeAspect
        }
    }

    DisposableEffect(playerLayer) {
        bindIosPip(iosPlayer, playerLayer)
        onDispose { }
    }

    UIKitView(
        factory = { PlayerHostView(playerLayer) },
        modifier = modifier,
        update = { playerLayer.player = avPlayer },
        // interactionMode = null: native view does not steal touches from Compose.
        properties = UIKitInteropProperties(
            interactionMode = null,
            isNativeAccessibilityEnabled = false,
        ),
    )
}
