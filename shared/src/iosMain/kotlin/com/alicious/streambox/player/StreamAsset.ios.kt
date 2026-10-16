package com.alicious.streambox.player

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import platform.AVFoundation.AVURLAsset
import platform.AVFoundation.AVURLAssetHTTPUserAgentKey
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSURL

@OptIn(ExperimentalForeignApi::class)
internal fun createStreamAsset(url: NSURL, userAgent: String?): AVURLAsset =
    AVURLAsset(uRL = url, options = streamAssetOptions(userAgent))

@OptIn(ExperimentalForeignApi::class)
internal fun streamAssetOptions(
    userAgent: String?,
    osMajorVersion: Long = NSProcessInfo.processInfo.operatingSystemVersion.useContents { majorVersion },
): Map<Any?, *>? {
    // The deployment target includes iOS 15. Do not access the iOS 16 symbol there.
    if (osMajorVersion < 16 || userAgent.isNullOrBlank() || '\r' in userAgent || '\n' in userAgent) {
        return null
    }
    // Omitting the option keeps AVFoundation's default User-Agent unchanged.
    return mapOf(AVURLAssetHTTPUserAgentKey to userAgent)
}
