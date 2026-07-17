package com.alicious.streambox.platform

import com.alicious.streambox.config.AppConfig
import platform.Foundation.NSBundle

actual fun platformAppVersion(): String {
    val fromBundle = NSBundle.mainBundle.objectForInfoDictionaryKey("CFBundleShortVersionString") as? String
    return fromBundle?.takeIf { it.isNotBlank() } ?: AppConfig.APP_VERSION
}
