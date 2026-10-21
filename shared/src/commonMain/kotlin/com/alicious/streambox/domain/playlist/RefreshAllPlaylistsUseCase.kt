package com.alicious.streambox.domain.playlist

import com.alicious.streambox.domain.m3u.ImportM3uPlaylistUseCase
import com.alicious.streambox.domain.m3u.M3uImportResult
import com.alicious.streambox.domain.model.SourceType
import com.alicious.streambox.domain.repository.PlaylistRepository
import com.alicious.streambox.domain.xtream.ImportXtreamPlaylistUseCase
import com.alicious.streambox.domain.xtream.XtreamImportResult
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex

sealed interface RefreshAllResult {
    data class Success(val updatedCount: Int) : RefreshAllResult
    data object Busy : RefreshAllResult
    data object Empty : RefreshAllResult
    data class PartialFailure(
        val updatedCount: Int,
        val failedName: String,
        val message: String,
    ) : RefreshAllResult
}

class RefreshAllPlaylistsUseCase(
    private val repository: PlaylistRepository,
    private val importM3u: ImportM3uPlaylistUseCase,
    private val importXtream: ImportXtreamPlaylistUseCase,
) {
    private val mutex = Mutex()
    suspend operator fun invoke(): RefreshAllResult {
        if (!mutex.tryLock()) return RefreshAllResult.Busy
        return try { refresh() } finally { mutex.unlock() }
    }
    private suspend fun refresh(): RefreshAllResult {
        // Media-server sources hold no channels, so there is nothing to refresh.
        val playlists = repository.observePlaylists().first().filter { it.sourceType != SourceType.MEDIA_SERVER }
        if (playlists.isEmpty()) return RefreshAllResult.Empty

        var updated = 0
        for (playlist in playlists) {
            when (playlist.sourceType) {
                SourceType.M3U -> {
                    val url = playlist.m3uUrl?.trim().orEmpty()
                    if (url.isEmpty()) {
                        return RefreshAllResult.PartialFailure(
                            updatedCount = updated,
                            failedName = playlist.name,
                            message = "Missing M3U URL",
                        )
                    }
                    when (
                        val result = importM3u(
                            url = url,
                            name = playlist.name,
                            userAgent = playlist.userAgent,
                            playlistId = playlist.id,
                            refreshExisting = true,
                        )
                    ) {
                        is M3uImportResult.Success -> updated++
                        is M3uImportResult.Failure -> {
                            return RefreshAllResult.PartialFailure(
                                updatedCount = updated,
                                failedName = playlist.name,
                                message = result.error::class.simpleName.orEmpty(),
                            )
                        }
                    }
                }
                SourceType.MEDIA_SERVER -> Unit
                SourceType.XTREAM -> {
                    val server = playlist.xtreamServerUrl.orEmpty()
                    val user = playlist.xtreamUsername.orEmpty()
                    val pass = playlist.xtreamPassword.orEmpty()
                    if (server.isBlank() || user.isBlank() || pass.isBlank()) {
                        return RefreshAllResult.PartialFailure(
                            updatedCount = updated,
                            failedName = playlist.name,
                            message = "Missing XTREAM credentials",
                        )
                    }
                    when (
                        val result = importXtream(
                            serverUrl = server,
                            username = user,
                            password = pass,
                            name = playlist.name,
                            playlistId = playlist.id,
                            refreshExisting = true,
                        )
                    ) {
                        is XtreamImportResult.Success -> updated++
                        is XtreamImportResult.Failure -> {
                            return RefreshAllResult.PartialFailure(
                                updatedCount = updated,
                                failedName = playlist.name,
                                message = result.error::class.simpleName.orEmpty(),
                            )
                        }
                    }
                }
            }
        }
        return RefreshAllResult.Success(updated)
    }
}
