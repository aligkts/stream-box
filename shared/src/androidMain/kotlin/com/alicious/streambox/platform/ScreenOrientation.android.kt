package com.alicious.streambox.platform

import android.content.pm.ActivityInfo
import com.alicious.streambox.player.AndroidActivityHolder

actual fun setLandscapeLocked(locked: Boolean) {
    val activity = AndroidActivityHolder.current() ?: return
    activity.requestedOrientation = if (locked) {
        ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    } else {
        ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }
}
