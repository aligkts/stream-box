package com.alicious.streambox.presentation.screens.about

import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSBundle
import platform.Foundation.NSString
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.stringWithContentsOfFile

@OptIn(ExperimentalForeignApi::class)
private fun readBundled(name: String): String? {
    val path = NSBundle.mainBundle.pathForResource(name, "txt", "ThirdParty") ?: return null
    return NSString.stringWithContentsOfFile(path, NSUTF8StringEncoding, null)
}

actual fun bundledThirdPartyNotices(): List<ThirdPartyNotice> {
    val notice = readBundled("MobileVLCKit-NOTICE") ?: return emptyList()
    val license = readBundled("MobileVLCKit-COPYING") ?: return emptyList()
    val parsed = parseNotice(notice, license, readBundled("MobileVLCKit-COMPONENTS")) ?: return emptyList()
    return listOf(parsed)
}
