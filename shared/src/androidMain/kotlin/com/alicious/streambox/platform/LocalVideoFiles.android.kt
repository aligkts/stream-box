package com.alicious.streambox.platform

import android.content.Context
import android.net.Uri
import com.alicious.streambox.subtitles.MAX_SUBTITLE_BYTES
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

    actual fun readSubtitle(fileName: String): String? {
        val file = fileFor(fileName) ?: return null
        return try {
            if (!file.isFile || file.length() > MAX_SUBTITLE_BYTES) null else file.readText(Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    actual fun writeSubtitle(fileName: String, text: String): Boolean {
        val file = fileFor(fileName) ?: return false
        val part = File(file.parentFile, "$fileName.part")
        return try {
            file.parentFile?.mkdirs()
            part.writeText(text, Charsets.UTF_8)
            if (part.renameTo(file)) true else {
                part.delete()
                false
            }
        } catch (_: Exception) {
            part.delete()
            false
        }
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
