package com.alicious.streambox.domain.model

enum class MediaServerKind {
    JELLYFIN,
    EMBY,
    ;

    companion object {
        /** Null for a value this version does not know (e.g. written by a newer app), instead of a crash. */
        fun fromStorage(value: String): MediaServerKind? = entries.firstOrNull { it.name == value }
    }
}
