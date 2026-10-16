package com.alicious.streambox.platform

actual object LocalVideoFiles {
    actual val isSupported: Boolean = false

    actual fun url(fileName: String): String? = null

    actual fun delete(fileName: String) = Unit
}
