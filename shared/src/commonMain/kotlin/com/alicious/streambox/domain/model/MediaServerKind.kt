package com.alicious.streambox.domain.model

enum class MediaServerKind {
    JELLYFIN,
    EMBY,
    ;

    companion object {
        fun fromStorage(value: String): MediaServerKind =
            entries.firstOrNull { it.name == value }
                ?: error("Unknown MediaServerKind: $value")
    }
}
