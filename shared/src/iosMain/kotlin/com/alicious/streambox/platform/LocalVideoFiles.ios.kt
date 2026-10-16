package com.alicious.streambox.platform

import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSURL
import platform.Foundation.NSUserDomainMask

actual object LocalVideoFiles {
    actual val isSupported: Boolean = true

    /** Application Support/Videos; the iOS importer writes here too. Paths change between installs, names do not. */
    private fun directory(): String? =
        (NSSearchPathForDirectoriesInDomains(NSApplicationSupportDirectory, NSUserDomainMask, true).firstOrNull() as? String)
            ?.let { "$it/Videos" }

    private fun path(fileName: String): String? {
        if (fileName.isEmpty() || fileName.contains('/')) return null
        return directory()?.let { "$it/$fileName" }
    }

    actual fun url(fileName: String): String? {
        val path = path(fileName) ?: return null
        if (!NSFileManager.defaultManager.fileExistsAtPath(path)) return null
        return NSURL.fileURLWithPath(path).absoluteString
    }

    @OptIn(ExperimentalForeignApi::class)
    actual fun delete(fileName: String) {
        val path = path(fileName) ?: return
        NSFileManager.defaultManager.removeItemAtPath(path, error = null)
    }
}
