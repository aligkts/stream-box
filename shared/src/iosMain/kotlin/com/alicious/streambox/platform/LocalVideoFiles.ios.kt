package com.alicious.streambox.platform

import com.alicious.streambox.subtitles.MAX_SUBTITLE_BYTES
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSFileSize
import platform.Foundation.NSNumber
import platform.Foundation.NSString
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.create
import platform.Foundation.stringWithContentsOfFile
import platform.Foundation.writeToFile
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

    @OptIn(ExperimentalForeignApi::class)
    actual fun readSubtitle(fileName: String): String? {
        val path = path(fileName) ?: return null
        val attributes = NSFileManager.defaultManager.attributesOfItemAtPath(path, error = null) ?: return null
        val size = (attributes[NSFileSize] as? NSNumber)?.longLongValue ?: return null
        if (size > MAX_SUBTITLE_BYTES) return null
        return NSString.stringWithContentsOfFile(path, encoding = NSUTF8StringEncoding, error = null)
    }

    @OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
    actual fun writeSubtitle(fileName: String, text: String): Boolean {
        val path = path(fileName) ?: return false
        val directory = directory() ?: return false
        val manager = NSFileManager.defaultManager
        manager.createDirectoryAtPath(directory, withIntermediateDirectories = true, attributes = null, error = null)
        // atomically = true writes a temporary file and renames it over the target.
        return NSString.create(string = text).writeToFile(path, atomically = true, encoding = NSUTF8StringEncoding, error = null)
    }
}
