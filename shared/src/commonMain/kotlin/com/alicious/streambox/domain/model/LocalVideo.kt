package com.alicious.streambox.domain.model

/** A video the user imported from Files or Photos; the file lives in the app's own storage. */
data class LocalVideo(
    val id: String,
    val title: String,
    val fileName: String,
    val durationMillis: Long,
    val positionMillis: Long,
    val sizeBytes: Long,
    val addedAt: Long,
    /** The user's subtitle file stored next to the video in app storage, if any. */
    val subtitleFileName: String? = null,
)
