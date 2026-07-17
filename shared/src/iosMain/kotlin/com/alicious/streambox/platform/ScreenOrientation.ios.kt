package com.alicious.streambox.platform

import platform.Foundation.NSNotificationCenter

object IosOrientationLock {
    var landscapeLocked: Boolean = false
}

private const val ORIENTATION_LOCK_CHANGED = "StreamBoxOrientationLockChanged"

actual fun setLandscapeLocked(locked: Boolean) {
    IosOrientationLock.landscapeLocked = locked
    // AppDelegate (Swift) listens and applies supported orientations / geometry update.
    NSNotificationCenter.defaultCenter.postNotificationName(
        aName = ORIENTATION_LOCK_CHANGED,
        `object` = null,
    )
}
