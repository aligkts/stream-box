package com.alicious.streambox.domain.model

data class Category(
    val id: String,
    val playlistId: String,
    val name: String,
    val sortOrder: Long = 0,
)
