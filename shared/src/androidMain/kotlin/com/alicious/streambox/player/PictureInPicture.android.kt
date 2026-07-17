package com.alicious.streambox.player

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.util.Rational
import androidx.activity.ComponentActivity
import java.lang.ref.WeakReference

object AndroidActivityHolder {
    @Volatile
    var activityRef: WeakReference<ComponentActivity>? = null

    fun current(): ComponentActivity? = activityRef?.get()
}

actual fun isPictureInPictureSupported(): Boolean {
    val activity = AndroidActivityHolder.current() ?: return false
    return Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
        activity.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE)
}

actual fun enterPictureInPicture(): Boolean {
    val activity = AndroidActivityHolder.current() ?: return false
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
    if (!isPictureInPictureSupported()) return false
    return runCatching {
        val params = PictureInPictureParams.Builder()
            .setAspectRatio(Rational(16, 9))
            .build()
        activity.enterPictureInPictureMode(params)
    }.getOrDefault(false)
}

fun Context.findActivity(): Activity? {
    var ctx = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}
