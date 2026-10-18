package com.alicious.streambox.platform

import platform.UIKit.UIView

/** Native views the iOS app supplies for the Cast tab; assigned from Swift. */
object IosScreenMirrorViews {
    var makeBroadcastButton: (() -> UIView)? = null
}
