package com.alicious.streambox.platform

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Where imported videos are stored. Only iOS keeps them (they are for the car screen). */
expect object LocalVideoFiles {
    val isSupported: Boolean

    /** Playable URL of a stored video, or null when the file is missing. */
    fun url(fileName: String): String?

    fun delete(fileName: String)
}

enum class ImportStatus { IDLE, IMPORTING, FAILED }

/**
 * Lets the phone Videos screen open the system pickers. The iOS app assigns [pickFromFiles] and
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
