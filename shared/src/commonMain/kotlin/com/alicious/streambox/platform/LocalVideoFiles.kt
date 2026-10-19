package com.alicious.streambox.platform

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Where imported videos are stored. */
expect object LocalVideoFiles {
    val isSupported: Boolean

    /** Playable URL of a stored video, or null when the file is missing. */
    fun url(fileName: String): String?

    fun delete(fileName: String)

    /** UTF-8 text of a stored subtitle file; null when missing, unreadable or larger than MAX_SUBTITLE_BYTES. */
    fun readSubtitle(fileName: String): String?

    /** Writes [text] as UTF-8 through a temporary file, so a failure never leaves a half-written subtitle. */
    fun writeSubtitle(fileName: String, text: String): Boolean
}

enum class ImportStatus { IDLE, IMPORTING, FAILED }

/**
 * Lets the phone Videos screen open the system pickers. The platform app assigns [pickFromFiles] and
 * [pickFromPhotos]; the copy into app storage happens there and reports back through [report].
 */
object LocalVideoImport {
    var pickFromFiles: (() -> Unit)? = null
    var pickFromPhotos: (() -> Unit)? = null

    private val _status = MutableStateFlow(ImportStatus.IDLE)
    val status: StateFlow<ImportStatus> = _status.asStateFlow()

    fun report(status: ImportStatus) {
        _status.value = status
    }
}
