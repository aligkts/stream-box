package com.alicious.streambox.platform

import com.alicious.streambox.config.AppConfig
import platform.Foundation.NSBundle
import platform.UIKit.UIDevice

actual fun platformAppVersion(): String {
    val fromBundle = NSBundle.mainBundle.objectForInfoDictionaryKey("CFBundleShortVersionString") as? String
    return fromBundle?.takeIf { it.isNotBlank() } ?: AppConfig.APP_VERSION
}

actual fun platformDeviceModel(): String = UIDevice.currentDevice.model.ifBlank { "iOS" }
