package com.alicious.streambox.platform

import android.content.Context
import android.os.Build
import com.alicious.streambox.config.AppConfig

object AndroidAppContext {
    @Volatile
    var application: Context? = null
}

actual fun platformAppVersion(): String {
    val context = AndroidAppContext.application ?: return AppConfig.APP_VERSION
    return runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName
    }.getOrNull()?.takeIf { it.isNotBlank() } ?: AppConfig.APP_VERSION
}

actual fun platformDeviceModel(): String = Build.MODEL?.takeIf { it.isNotBlank() } ?: "Android"
