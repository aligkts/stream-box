package com.alicious.streambox.player

import platform.AVFoundation.AVPlayerItem
import platform.AVFoundation.AVPlayerItemErrorLogEvent
import platform.AVFoundation.errorLog
import platform.Foundation.NSError
import platform.Foundation.NSUnderlyingErrorKey

private const val MAX_UNDERLYING_DEPTH = 5

/** Reads only domain and code from the error chain; userInfo strings (URLs) never enter the facts. */
internal fun nativeErrorFacts(error: NSError?, httpStatus: Long?): NativeErrorFacts {
    val codes = mutableListOf<ErrorCode>()
    var current = error
    while (current != null && codes.size <= MAX_UNDERLYING_DEPTH) {
        codes += ErrorCode(current.domain ?: "", current.code)
        current = current.userInfo[NSUnderlyingErrorKey] as? NSError
    }
    return NativeErrorFacts(codes, httpStatus?.takeIf { it in 400L..599L }?.toInt())
}

/** HTTP status of the most recent error-log event (HLS segment/playlist fetches), if any. */
internal fun lastHttpStatus(item: AVPlayerItem): Long? =
    (item.errorLog()?.events?.lastOrNull() as? AVPlayerItemErrorLogEvent)?.errorStatusCode
