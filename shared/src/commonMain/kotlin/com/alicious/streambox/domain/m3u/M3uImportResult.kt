package com.alicious.streambox.domain.m3u

sealed interface M3uImportError {
    data object InvalidUrl : M3uImportError
    data class HttpStatus(val code: Int) : M3uImportError
    data class Network(val message: String?) : M3uImportError
    data object EmptyPlaylist : M3uImportError
    data class Unexpected(val message: String?) : M3uImportError
}

sealed interface M3uImportResult {
    data class Success(
        val playlistId: String,
        val channelCount: Int,
        val categoryCount: Int,
    ) : M3uImportResult

    data class Failure(val error: M3uImportError) : M3uImportResult
}
