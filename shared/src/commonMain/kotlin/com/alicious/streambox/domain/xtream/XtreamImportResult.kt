package com.alicious.streambox.domain.xtream

sealed interface XtreamImportError {
    data object InvalidInput : XtreamImportError
    data object AuthFailed : XtreamImportError
    data class HttpStatus(val code: Int) : XtreamImportError
    data class Network(val message: String?) : XtreamImportError
    data object EmptyLiveList : XtreamImportError
    data class Unexpected(val message: String?) : XtreamImportError
}

sealed interface XtreamImportResult {
    data class Success(
        val playlistId: String,
        val channelCount: Int,
        val categoryCount: Int,
    ) : XtreamImportResult

    data class Failure(val error: XtreamImportError) : XtreamImportResult
}
