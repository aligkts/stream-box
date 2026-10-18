package com.alicious.streambox.platform

import android.content.Context
import android.net.Uri
import java.io.File

actual object LocalVideoFiles {
    actual val isSupported: Boolean = true

    actual fun url(fileName: String): String? {
        val file = fileFor(fileName) ?: return null
        return if (file.isFile) Uri.fromFile(file).toString() else null
    }

    actual fun delete(fileName: String) {
        fileFor(fileName)?.delete()
    }

    private fun fileFor(fileName: String): File? {
        if (fileName.isEmpty() || fileName == "." || fileName == ".." || fileName.contains('/')) return null
        val context = AndroidAppContext.application ?: return null
        return File(localVideosDirectory(context), fileName)
    }
}

/**
 * True when [url] is a file:// URL of a file directly inside filesDir/Videos (what [LocalVideoFiles.url]
 * returns). The player only opens file:// for these; channels and casts stay http(s) only.
 */
internal fun isLocalVideoFileUrl(url: String): Boolean {
    val uri = runCatching { Uri.parse(url.trim()) }.getOrNull() ?: return false
    if (!uri.scheme.equals("file", ignoreCase = true)) return false
    val path = uri.path ?: return false
    val context = AndroidAppContext.application ?: return false
    return runCatching {
        File(path).canonicalFile.parentFile == localVideosDirectory(context).canonicalFile
    }.getOrDefault(false)
}

internal fun localVideosDirectory(context: Context): File = File(context.filesDir, "Videos")
