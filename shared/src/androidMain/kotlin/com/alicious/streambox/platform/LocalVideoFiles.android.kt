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
        if (fileName.isEmpty() || fileName.contains('/')) return null
        val context = AndroidAppContext.application ?: return null
        return File(localVideosDirectory(context), fileName)
    }
}

internal fun localVideosDirectory(context: Context): File = File(context.filesDir, "Videos")
