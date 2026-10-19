package com.alicious.streambox.domain.model

data class Playlist(
    val id: String,
    val name: String,
    val sourceType: SourceType,
    val m3uUrl: String? = null,
    val userAgent: String? = null,
    val xtreamServerUrl: String? = null,
    val xtreamUsername: String? = null,
    val xtreamPassword: String? = null,
    val mediaServerKind: MediaServerKind? = null,
    val mediaServerUrl: String? = null,
    val mediaServerUserId: String? = null,
    val mediaServerUserName: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
    val channelCount: Long = 0,
)
