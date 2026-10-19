package com.alicious.streambox.domain.model

enum class SourceType {
    M3U,
    XTREAM,
    MEDIA_SERVER,
    ;

    companion object {
        fun fromStorage(value: String): SourceType =
            entries.firstOrNull { it.name == value }
                ?: error("Unknown SourceType: $value")
    }
}
