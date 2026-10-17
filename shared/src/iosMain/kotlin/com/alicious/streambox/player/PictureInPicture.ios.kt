package com.alicious.streambox.player

import kotlinx.cinterop.ExperimentalForeignApi
import platform.AVFoundation.AVPlayerLayer
import platform.AVKit.AVPictureInPictureController
import platform.Foundation.NSNotificationCenter
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationDidEnterBackgroundNotification

private var pipController: AVPictureInPictureController? = null
private var playerLayer: AVPlayerLayer? = null

@OptIn(ExperimentalForeignApi::class)
internal fun bindIosPip(player: IosStreamPlayer, layer: AVPlayerLayer) {
    playerLayer = layer
    if (AVPictureInPictureController.isPictureInPictureSupported()) {
        pipController = AVPictureInPictureController(playerLayer = layer)
    }
}

/** The native layer PiP is bound to, if any. */
internal fun boundIosPipLayer(): AVPlayerLayer? = playerLayer

@OptIn(ExperimentalForeignApi::class)
internal fun unbindIosPip(layer: AVPlayerLayer) {
    if (playerLayer === layer) {
        pipController?.stopPictureInPicture()
        pipController = null
        playerLayer = null
    }
}

actual fun isPictureInPictureSupported(): Boolean =
    AVPictureInPictureController.isPictureInPictureSupported()

@OptIn(ExperimentalForeignApi::class)
actual fun enterPictureInPicture(): Boolean {
    val controller = pipController ?: return false
    if (!controller.isPictureInPicturePossible()) return false
    return runCatching {
        controller.startPictureInPicture()
        true
    }.getOrDefault(false)
}

/**
 * Best-effort: when app backgrounds while player is active, start PiP if possible.
 */
@OptIn(ExperimentalForeignApi::class)
fun registerIosPipBackgroundObserver() {
    NSNotificationCenter.defaultCenter.addObserverForName(
        name = UIApplicationDidEnterBackgroundNotification,
        `object` = null,
        queue = null,
    ) { _ ->
        if (PipSession.active && PipSession.autoEnabled) {
            enterPictureInPicture()
        }
    }
}
