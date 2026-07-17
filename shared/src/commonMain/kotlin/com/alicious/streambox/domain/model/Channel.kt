package com.alicious.streambox.domain.model

data class Channel(
    val id: String,
    val playlistId: String,
    val categoryId: String? = null,
    val name: String,
    val streamUrl: String,
    val logoUrl: String? = null,
    val isFavorite: Boolean = false,
    val sortOrder: Long = 0,
)
